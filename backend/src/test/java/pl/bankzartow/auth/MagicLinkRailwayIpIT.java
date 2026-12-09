package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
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
 * Integration tests for the X_REAL_IP client IP source mode (T-024, Railway
 * owner-accepted trade-off). Verifies independent counters per X-Real-IP value,
 * fail-closed on absent/malformed header, and that XFF/Forwarded headers are
 * completely ignored (never used as a fallback or as a source).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, MagicLinkRailwayIpIT.TestConfig.class})
class MagicLinkRailwayIpIT {

    static final String ALLOWED_EMAIL = "owner@example.test";
    static final String PUBLIC_URL = "https://bank.example.test";
    static final int ISSUE_IP_LIMIT = 3;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> ALLOWED_EMAIL);
        registry.add("app.public-url", () -> PUBLIC_URL);
        registry.add("app.magic-link.rate.window-minutes", () -> "15");
        registry.add("app.magic-link.rate.issue-ip-max", () -> String.valueOf(ISSUE_IP_LIMIT));
        registry.add("app.magic-link.rate.issue-address-max", () -> "100");
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "100");
        registry.add("app.magic-link.rate.client-ip-source", () -> "X_REAL_IP");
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
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MagicLinkRateLimiter rateLimiter;

    @Autowired
    private MockMagicLinkMailer mailer;

    @BeforeEach
    void resetState() {
        rateLimiter.clearAll();
        mailer.reset();
    }

    // ── Independent counters per X-Real-IP ───────────────────────────────────

    @Test
    void twoClientsWithDifferentXRealIpHaveIndependentCounters() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();

        // Client IP 1 — exhaust its limit
        for (int i = 0; i < ISSUE_IP_LIMIT; i++) {
            assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                    Map.of("X-Real-IP", "1.1.1.1")).statusCode())
                    .as("IP 1 within limit on request %d", i + 1)
                    .isEqualTo(202);
        }
        assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL, Map.of("X-Real-IP", "1.1.1.1"))
                .statusCode())
                .as("IP 1 over limit → 429")
                .isEqualTo(429);

        // Client IP 2 — independent counter, still within its own limit
        for (int i = 0; i < ISSUE_IP_LIMIT; i++) {
            assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                    Map.of("X-Real-IP", "2.2.2.2")).statusCode())
                    .as("IP 2 counter is independent; request %d within its own limit", i + 1)
                    .isEqualTo(202);
        }
        assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL, Map.of("X-Real-IP", "2.2.2.2"))
                .statusCode())
                .as("IP 2 over its own limit → 429")
                .isEqualTo(429);
    }

    // ── Fail-closed on absent X-Real-IP ──────────────────────────────────────

    @Test
    void requestWithoutXRealIpHeaderYields429() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();
        // No X-Real-IP header → header is null → parseCanonicalIp(null) → empty → 429
        HttpResponse<String> resp = client.postMagicLink(ALLOWED_EMAIL);
        assertThat(resp.statusCode())
                .as("absent X-Real-IP in X_REAL_IP mode is fail-closed → 429")
                .isEqualTo(429);
        assertThat(mailer.sentMails()).isEmpty();
    }

    // ── XFF is ignored (not used as fallback) ────────────────────────────────

    @Test
    void xForwardedForIsIgnoredWhenXRealIpAbsent() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();
        // XFF present but no X-Real-IP → fail-closed, XFF is not used
        HttpResponse<String> resp = client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("X-Forwarded-For", "9.9.9.9"));
        assertThat(resp.statusCode())
                .as("X-Forwarded-For is not a fallback for X-Real-IP → 429")
                .isEqualTo(429);
    }

    @Test
    void xForwardedForIsIgnoredWhenXRealIpPresent() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();
        // Both XFF and X-Real-IP present: X-Real-IP is used, XFF is ignored.
        // Exhaust the X-Real-IP counter, verify XFF value does not create a separate counter.
        for (int i = 0; i < ISSUE_IP_LIMIT; i++) {
            client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                    Map.of("X-Real-IP", "3.3.3.3", "X-Forwarded-For", "9.9.9.9"));
        }
        // X-Real-IP 3.3.3.3 is now exhausted
        HttpResponse<String> over = client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("X-Real-IP", "3.3.3.3", "X-Forwarded-For", "9.9.9.9"));
        assertThat(over.statusCode())
                .as("X-Real-IP counter exhausted; XFF value is not used → 429")
                .isEqualTo(429);
        // A fresh request with XFF=9.9.9.9 but no X-Real-IP is still 429 (fail-closed, XFF not used)
        HttpResponse<String> xffOnly = client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("X-Forwarded-For", "9.9.9.9"));
        assertThat(xffOnly.statusCode())
                .as("XFF-only request is still fail-closed in X_REAL_IP mode → 429")
                .isEqualTo(429);
    }

    @Test
    void forwardedHeaderIsIgnored() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();
        // RFC 7239 Forwarded header present but no X-Real-IP → fail-closed
        HttpResponse<String> resp = client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("Forwarded", "for=9.9.9.9"));
        assertThat(resp.statusCode())
                .as("Forwarded header is not used as a fallback in X_REAL_IP mode → 429")
                .isEqualTo(429);
    }

    // ── Malformed X-Real-IP ───────────────────────────────────────────────────

    @Test
    void malformedXRealIpYields429() throws Exception {
        MagicLinkRequestTestClient client = new MagicLinkRequestTestClient(port);
        client.bootstrapCsrf();
        // Hostname instead of IP
        assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("X-Real-IP", "evil.com")).statusCode())
                .as("hostname in X-Real-IP is rejected → 429")
                .isEqualTo(429);
        // Comma-separated list (XFF spoof attempt)
        assertThat(client.postMagicLinkWithHeaders(ALLOWED_EMAIL,
                Map.of("X-Real-IP", "1.2.3.4,5.6.7.8")).statusCode())
                .as("comma-list in X-Real-IP is rejected → 429")
                .isEqualTo(429);
    }
}
