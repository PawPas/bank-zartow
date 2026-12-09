package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.MutableClock;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * HTTP integration tests for the gate with DELIVERY present but LIMITER absent
 * (T-024 KA: "bez limiter pozostaje zamknięta"). Verifies that both the request
 * and confirm endpoints return 404, no mail or token is issued, and an existing
 * valid token is untouched after a gate-closed confirm attempt.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, MagicLinkGateDeliveryOnlyIT.TestConfig.class})
class MagicLinkGateDeliveryOnlyIT {

    static final String ALLOWED_EMAIL = "owner@example.test";
    static final String PUBLIC_URL = "https://bank.example.test";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> ALLOWED_EMAIL);
        registry.add("app.public-url", () -> PUBLIC_URL);
        // Suppress the LIMITER capability bean so the gate sees DELIVERY but not LIMITER
        registry.add("app.magic-link.rate.limiter-capability.enabled", () -> "false");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-11-28T10:00:00Z"));
        }

        @Bean
        MockMagicLinkMailer mockMailer() {
            return new MockMagicLinkMailer();
        }

        @Bean
        MagicLinkCapability deliveryCapability() {
            return MagicLinkCapability.DELIVERY;
        }
        // LIMITER is NOT declared — gate will stay closed
    }

    @LocalServerPort
    private int port;

    @Autowired
    private LoginTokenRepository repository;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private MockMagicLinkMailer mailer;

    private MagicLinkRequestTestClient requestHttp;
    private MagicLinkConfirmHttpClient confirmHttp;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        mailer.reset();
        requestHttp = new MagicLinkRequestTestClient(port);
        confirmHttp = new MagicLinkConfirmHttpClient(port);
    }

    @Test
    void requestEndpointReturns404WhenLimiterCapabilityAbsent() throws Exception {
        requestHttp.bootstrapCsrf();
        HttpResponse<String> resp = requestHttp.postMagicLink(ALLOWED_EMAIL);
        assertThat(resp.statusCode())
                .as("gate closed (DELIVERY present, LIMITER absent) → 404")
                .isEqualTo(404);
        assertThat(mailer.sentMails()).as("no mail sent when gate is closed").isEmpty();
        assertThat(repository.count()).as("no token issued when gate is closed").isZero();
    }

    @Test
    void confirmEndpointReturns404WhenLimiterCapabilityAbsent() throws Exception {
        confirmHttp.bootstrapSession();
        HttpResponse<String> resp = confirmHttp.confirm("some-token-value");
        assertThat(resp.statusCode())
                .as("confirm gate closed (DELIVERY present, LIMITER absent) → 404")
                .isEqualTo(404);
    }

    @Test
    void existingValidTokenIsUntouchedAfterGateClosedConfirmAttempt() throws Exception {
        // Issue a token directly (bypasses gate — tokenService has no gate check)
        String token = tokenService.issue().token();
        assertThat(repository.findByTokenHash(LoginTokenCodec.sha256Hex(token)))
                .as("token exists before gate-closed confirm attempt")
                .isPresent();

        // Confirm via closed gate → 404, token must NOT be consumed
        confirmHttp.bootstrapSession();
        assertThat(confirmHttp.confirm(token).statusCode()).isEqualTo(404);

        assertThat(repository.findByTokenHash(LoginTokenCodec.sha256Hex(token)))
                .get()
                .satisfies(t -> assertThat(t.getUsedAt())
                        .as("gate-closed confirm does not consume the token")
                        .isNull());
    }
}
