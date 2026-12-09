package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Configuration integration tests for the Resend mail adapter (task T-025):
 * <ul>
 *   <li>Without mail env vars: no {@link ResendMagicLinkMailer} bean, no
 *       {@link MagicLinkCapability#DELIVERY} — gate closed, both endpoints 404.
 *   <li>With both mail vars set: {@link ResendMagicLinkMailer} is the active
 *       {@link MagicLinkMailer} and DELIVERY is declared — gate opens when all
 *       other prerequisites are also met.
 * </ul>
 * No real Resend API calls are made in either case.
 */
class ResendMailerConfigIT {

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    @Import(TestcontainersConfiguration.class)
    class WithoutMailConfig {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            // APP_MAIL_RESEND_API_KEY and APP_MAIL_RESEND_SENDER intentionally absent.
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @LocalServerPort
        private int port;

        @Autowired
        private ApplicationContext context;

        @Test
        void noResendMailerBeanAndNoDeliveryCapabilityWithoutMailConfig() {
            assertThat(context.getBeanNamesForType(ResendMagicLinkMailer.class))
                    .as("ResendMagicLinkMailer must not exist without mail env vars")
                    .isEmpty();
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY capability must not be declared without adapter config")
                    .doesNotContain(MagicLinkCapability.DELIVERY);
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate stays closed without DELIVERY capability")
                    .isFalse();
        }

        @Test
        void requestEndpointReturns404WithoutMailConfig() throws Exception {
            MagicLinkRequestTestClient http = new MagicLinkRequestTestClient(port);
            http.bootstrapCsrf();

            assertThat(http.postMagicLink("owner@example.test").statusCode())
                    .as("request endpoint must be inactive (404) without real adapter")
                    .isEqualTo(404);
        }

        @Test
        void confirmEndpointReturns404WithoutMailConfig() throws Exception {
            MagicLinkConfirmHttpClient http = new MagicLinkConfirmHttpClient(port);
            http.bootstrapSession();

            assertThat(http.confirm("some-token-value").statusCode())
                    .as("confirm endpoint must be inactive (404) without real adapter")
                    .isEqualTo(404);
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.NONE)
    @Import(TestcontainersConfiguration.class)
    class WithMailConfig {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            // Real adapter vars — a fake key is used; no actual API calls happen in this IT.
            registry.add("app.mail.resend.api-key", () -> "re_it_placeholder_key_no_calls");
            registry.add("app.mail.resend.sender", () -> "onboarding@resend.dev");
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @Autowired
        private ApplicationContext context;

        @Test
        void resendMailerIsActiveImplementationAndDeliveryCapabilityDeclared() {
            assertThat(context.getBeanNamesForType(MagicLinkMailer.class))
                    .as("exactly one MagicLinkMailer must be registered when mail vars are set")
                    .hasSize(1);
            assertThat(context.getBean(MagicLinkMailer.class))
                    .as("the active MagicLinkMailer must be the real adapter, not the mock (I8)")
                    .isInstanceOf(ResendMagicLinkMailer.class);
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY capability must be declared when adapter is configured")
                    .contains(MagicLinkCapability.DELIVERY);
        }

        @Test
        void gateIsOpenWithFullConfig() {
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate opens when both capabilities and address/URL are set")
                    .isTrue();
        }
    }
}
