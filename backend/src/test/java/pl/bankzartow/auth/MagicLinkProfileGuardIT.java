package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Profile-configuration matrix for the magic-link feature (task T-021, P1).
 * The {@code dev & !prod} expression on {@link MagicLinkDevConfig} and
 * {@link MagicLinkDevPreviewController} must keep the mock beans, capabilities
 * and dev-preview absent in every profile combination that includes {@code prod}
 * or that simply does not activate {@code dev}.
 *
 * <p>Each nested class is a separate Spring context. Covered here:
 * <ul>
 *   <li>{@code prod} — explicit production profile; the startup validator is
 *       active, so a complete magic-link config (including fake Resend credentials)
 *       is required; the gate is open with the real Resend adapter
 *   <li>{@code test} — custom profile unrelated to dev; gate stays closed
 *   <li>{@code dev,prod} — the critical combined case the {@code !prod}
 *       exclusion is designed to block; real Resend adapter, gate open
 *   <li>{@code prod,test} — a further mixed combination; real Resend adapter, gate open
 * </ul>
 *
 * <p>The no-profile (default production-like) case is covered by
 * {@link MagicLinkProductionGuardIT}; the pure {@code dev} case by
 * {@link MagicLinkDevPreviewIT}.
 */
class MagicLinkProfileGuardIT {

    // Fake credentials that satisfy ResendMailerConfig without real Resend access.
    // The mail send will fail (fake key), but the gate opens and the validator passes.
    static final String FAKE_RESEND_KEY = "re_test_fake";
    static final String FAKE_SENDER = "noreply@example.test";

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles("prod")
    class WithProdProfile {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            registry.add("app.mail.resend.api-key", () -> FAKE_RESEND_KEY);
            registry.add("app.mail.resend.sender", () -> FAKE_SENDER);
            // High rate limits so a single request does not exhaust counters.
            registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
            registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @LocalServerPort
        private int port;

        @Autowired
        private ApplicationContext context;

        @Autowired
        private LoginTokenRepository repository;

        @Test
        void prodProfileHasRealMailerDeliveryCapabilityAndGateIsOpen() {
            assertThat(context.getBeanNamesForType(MockMagicLinkMailer.class))
                    .as("mock mailer must not exist under prod profile (I8)")
                    .isEmpty();
            assertThat(context.getBeanNamesForType(ResendMagicLinkMailer.class))
                    .as("the real Resend adapter is registered when credentials are present")
                    .isNotEmpty();
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY is contributed by the real Resend adapter; LIMITER by the rate-limiter config")
                    .containsExactlyInAnyOrder(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER);
            assertThat(context.getBeanNamesForType(MagicLinkDevPreviewController.class))
                    .as("dev-preview must not exist under prod profile (I8)")
                    .isEmpty();
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate is open in prod profile with real Resend config (D-ML5)")
                    .isTrue();
        }

        @Test
        void prodProfileRequestEndpointIsActiveAndDevPreviewIsAbsent() throws Exception {
            MagicLinkRequestTestClient http = new MagicLinkRequestTestClient(port);
            http.bootstrapCsrf();

            // Gate is open, so the endpoint exists (202) even if the fake key causes
            // the actual mail delivery to fail.
            HttpResponse<String> requestResponse = http.postMagicLink("owner@example.test");
            assertThat(requestResponse.statusCode())
                    .as("magic-link request endpoint is active under prod profile")
                    .isEqualTo(202);

            HttpResponse<String> preview = http.get("/api/auth/magic-link/dev-preview");
            assertThat(preview.statusCode())
                    .as("dev-preview path is absent under prod profile")
                    .isEqualTo(404);
            assertThat(preview.body()).doesNotContain("#token=");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles("test")
    class WithTestProfile {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @LocalServerPort
        private int port;

        @Autowired
        private ApplicationContext context;

        @Autowired
        private LoginTokenRepository repository;

        @Test
        void testProfileHasNoMockBeansNoCapabilitiesAndGateIsClosed() {
            assertThat(context.getBeanNamesForType(MagicLinkMailer.class))
                    .as("no mailer bean in test profile")
                    .isEmpty();
            assertThat(context.getBeanNamesForType(MockMagicLinkMailer.class))
                    .as("mock mailer must not exist under test profile (I8)")
                    .isEmpty();
            // T-024 contributes LIMITER via MagicLinkRateLimiterConfig in every context.
            // DELIVERY must still be absent without Resend credentials.
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY must be absent without Resend config (I8); LIMITER is contributed by T-024")
                    .doesNotContain(MagicLinkCapability.DELIVERY);
            assertThat(context.getBeanNamesForType(MagicLinkDevPreviewController.class))
                    .as("dev-preview must not exist under test profile (I8)")
                    .isEmpty();
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate stays closed under test profile (no DELIVERY)")
                    .isFalse();
        }

        @Test
        void testProfileRequestEndpointReturns404AndDevPreviewIsAbsent() throws Exception {
            MagicLinkRequestTestClient http = new MagicLinkRequestTestClient(port);
            http.bootstrapCsrf();

            assertThat(http.postMagicLink("owner@example.test").statusCode()).isEqualTo(404);
            assertThat(repository.count()).isZero();

            HttpResponse<String> preview = http.get("/api/auth/magic-link/dev-preview");
            assertThat(preview.statusCode())
                    .as("dev-preview path is absent under test profile")
                    .isEqualTo(404);
            assertThat(preview.body()).doesNotContain("#token=");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles({"dev", "prod"})
    class WithDevAndProdProfiles {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            registry.add("app.mail.resend.api-key", () -> FAKE_RESEND_KEY);
            registry.add("app.mail.resend.sender", () -> FAKE_SENDER);
            registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
            registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @LocalServerPort
        private int port;

        @Autowired
        private ApplicationContext context;

        @Autowired
        private LoginTokenRepository repository;

        @Test
        void devAndProdCombinationExcludesMockAndUsesRealMailerWithGateOpen() {
            // The '!prod' in @Profile("dev & !prod") prevents the mock and its capabilities
            // from activating even when 'dev' is in the active profiles. The real Resend
            // adapter (from ResendMailerConfig, which has no profile restriction) is used.
            assertThat(context.getBeanNamesForType(MockMagicLinkMailer.class))
                    .as("mock mailer must not exist when prod is active alongside dev (I8)")
                    .isEmpty();
            assertThat(context.getBeanNamesForType(ResendMagicLinkMailer.class))
                    .as("real Resend adapter is registered (prod overrides dev; I8)")
                    .isNotEmpty();
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY from real Resend; LIMITER from rate-limiter config")
                    .containsExactlyInAnyOrder(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER);
            assertThat(context.getBeanNamesForType(MagicLinkDevPreviewController.class))
                    .as("dev-preview must not exist when prod is active alongside dev (I8)")
                    .isEmpty();
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate is open: dev+prod with real Resend config")
                    .isTrue();
        }

        @Test
        void devAndProdRequestEndpointIsActiveAndDevPreviewIsAbsent() throws Exception {
            MagicLinkRequestTestClient http = new MagicLinkRequestTestClient(port);
            http.bootstrapCsrf();

            assertThat(http.postMagicLink("owner@example.test").statusCode())
                    .as("magic-link request endpoint is active (gate open under dev+prod)")
                    .isEqualTo(202);

            HttpResponse<String> preview = http.get("/api/auth/magic-link/dev-preview");
            assertThat(preview.statusCode())
                    .as("dev-preview path is absent under dev+prod (I8)")
                    .isEqualTo(404);
            assertThat(preview.body()).doesNotContain("#token=");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles({"prod", "test"})
    class WithProdAndTestProfiles {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            registry.add("app.auth.email", () -> "owner@example.test");
            registry.add("app.public-url", () -> "https://bank.example.test");
            registry.add("app.mail.resend.api-key", () -> FAKE_RESEND_KEY);
            registry.add("app.mail.resend.sender", () -> FAKE_SENDER);
            registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
            registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
            registry.add("app.post.anthropic.enabled", () -> "false");
        }

        @LocalServerPort
        private int port;

        @Autowired
        private ApplicationContext context;

        @Autowired
        private LoginTokenRepository repository;

        @Test
        void prodAndTestCombinationHasRealMailerAndGateIsOpen() {
            assertThat(context.getBeanNamesForType(MagicLinkMailer.class))
                    .as("the real Resend mailer is present under prod+test")
                    .isNotEmpty();
            assertThat(context.getBeanNamesForType(MockMagicLinkMailer.class))
                    .as("mock mailer must not exist under prod+test (I8)")
                    .isEmpty();
            assertThat(Arrays.stream(context.getBeanNamesForType(MagicLinkCapability.class))
                    .map(n -> context.getBean(n, MagicLinkCapability.class))
                    .collect(Collectors.toSet()))
                    .as("DELIVERY from real Resend; LIMITER from rate-limiter config")
                    .containsExactlyInAnyOrder(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER);
            assertThat(context.getBeanNamesForType(MagicLinkDevPreviewController.class))
                    .as("dev-preview must not exist under prod+test (I8)")
                    .isEmpty();
            assertThat(context.getBean(MagicLinkGate.class).isOpen())
                    .as("gate is open under prod+test with real Resend config")
                    .isTrue();
        }

        @Test
        void prodAndTestRequestEndpointIsActiveAndDevPreviewIsAbsent() throws Exception {
            MagicLinkRequestTestClient http = new MagicLinkRequestTestClient(port);
            http.bootstrapCsrf();

            assertThat(http.postMagicLink("owner@example.test").statusCode())
                    .as("magic-link request endpoint is active (gate open under prod+test)")
                    .isEqualTo(202);

            HttpResponse<String> preview = http.get("/api/auth/magic-link/dev-preview");
            assertThat(preview.statusCode())
                    .as("dev-preview path is absent under prod+test (I8)")
                    .isEqualTo(404);
            assertThat(preview.body()).doesNotContain("#token=");
        }
    }
}
