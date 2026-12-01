package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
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
 * Integration tests for the magic-link rate limiter (T-024). Gate is open via
 * test capabilities (DELIVERY explicitly declared; LIMITER from the production
 * {@link MagicLinkRateLimiterConfig}). Configured with a short 1-minute window
 * and low limits so the tests are deterministic. The token TTL is set to 60
 * minutes — longer than the window — so tokens remain valid after a window
 * expiry. All timing uses {@link MutableClock} without any {@code Thread.sleep}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, MagicLinkRateLimitIT.TestConfig.class})
class MagicLinkRateLimitIT {

    static final String ALLOWED_EMAIL = "owner@example.test";
    static final String FOREIGN_EMAIL = "intruder@example.test";
    static final String PUBLIC_URL = "https://bank.example.test";
    static final String LINK_PREFIX = PUBLIC_URL + "/login/confirm#token=";

    private static final Instant BASE = Instant.parse("2026-11-28T10:00:00Z");

    /**
     * Short window (1 min) + low limits so the test stays fast and deterministic.
     * The IP limit is set to 20 so address-limit tests are not interfered with
     * by the IP counter (all requests in this IT come from the same loopback IP).
     * Tests that specifically verify the IP limit call {@code rateLimiter.clearAll()}
     * and use the IP_LIMIT constant to know when to expect a 429.
     */
    static final int IP_LIMIT = 20;
    static final int ADDRESS_LIMIT = 2;
    static final int CONFIRM_LIMIT = 3;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerCredentials(registry);
        registry.add("app.auth.email", () -> ALLOWED_EMAIL);
        registry.add("app.public-url", () -> PUBLIC_URL);
        // 60-minute TTL so tokens outlive the 1-minute rate-limit window
        registry.add("app.magic-link.ttl-minutes", () -> "60");
        registry.add("app.magic-link.rate.window-minutes", () -> "1");
        registry.add("app.magic-link.rate.issue-ip-max", () -> String.valueOf(IP_LIMIT));
        registry.add("app.magic-link.rate.issue-address-max", () -> String.valueOf(ADDRESS_LIMIT));
        registry.add("app.magic-link.rate.confirm-ip-max", () -> String.valueOf(CONFIRM_LIMIT));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(BASE);
        }

        @Bean
        MockMagicLinkMailer mockMailer() {
            return new MockMagicLinkMailer();
        }

        /** DELIVERY declared explicitly (test/dev config per epic §8). */
        @Bean
        MagicLinkCapability deliveryCapability() {
            return MagicLinkCapability.DELIVERY;
        }
        // LIMITER is contributed by production MagicLinkRateLimiterConfig.
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MutableClock clock;

    @Autowired
    private MockMagicLinkMailer mailer;

    @Autowired
    private LoginTokenRepository repository;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private MagicLinkRateLimiter rateLimiter;

    private MagicLinkRequestTestClient requestHttp;
    private MagicLinkConfirmHttpClient confirmHttp;

    @BeforeEach
    void resetState() {
        repository.deleteAll();
        mailer.reset();
        rateLimiter.clearAll();
        clock.setInstant(BASE);
        requestHttp = new MagicLinkRequestTestClient(port);
        confirmHttp = new MagicLinkConfirmHttpClient(port);
    }

    // ── KA: 429 on request IP limit ──────────────────────────────────────────

    @Test
    void ipLimitOnRequestYields429AfterExhaustingSlots() throws Exception {
        requestHttp.bootstrapCsrf();
        for (int i = 0; i < IP_LIMIT; i++) {
            assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode()).isEqualTo(202);
        }
        HttpResponse<String> over = requestHttp.postMagicLink(FOREIGN_EMAIL);
        assertThat(over.statusCode()).isEqualTo(429);
        assertThat(over.headers().firstValue("Content-Type").orElse(""))
                .as("429 is a ProblemDetail (CONVENTIONS.md)")
                .contains("application/problem+json");
    }

    @Test
    void windowExpiryResetsIpRequestLimit() throws Exception {
        requestHttp.bootstrapCsrf();
        // Exhaust the IP limit
        for (int i = 0; i < IP_LIMIT; i++) {
            requestHttp.postMagicLink(FOREIGN_EMAIL);
        }
        assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode()).isEqualTo(429);

        clock.advance(Duration.ofMinutes(1).plusSeconds(1));

        assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode())
                .as("after the window expires the IP limit is reset and requests are allowed again")
                .isEqualTo(202);
    }

    // ── KA: address limit is silent 202 ──────────────────────────────────────

    @Test
    void addressLimitYieldsSilent202ForAllowedAddressWithoutMailOrToken() throws Exception {
        requestHttp.bootstrapCsrf();
        // issueAddressMax = ADDRESS_LIMIT: first ADDRESS_LIMIT requests succeed for the allowed address
        for (int i = 0; i < ADDRESS_LIMIT; i++) {
            assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        }
        int mailsBefore = mailer.sentMails().size();
        long tokensBefore = repository.count();

        HttpResponse<String> over = requestHttp.postMagicLink(ALLOWED_EMAIL);

        assertThat(over.statusCode()).as("address limit → still 202 (I6)").isEqualTo(202);
        assertThat(over.body()).as("202 carries no body").isEmpty();
        assertThat(mailer.sentMails())
                .as("address limit silently drops: no mail sent")
                .hasSize(mailsBefore);
        assertThat(repository.count())
                .as("address limit silently drops: no new token")
                .isEqualTo(tokensBefore);
    }

    @Test
    void foreignAddressCounterIsIncrementedIndependentlyAndReachesThreshold() throws Exception {
        requestHttp.bootstrapCsrf();
        // Exhaust ALLOWED address limit (ADDRESS_LIMIT = 2 mails, then silent drop)
        for (int i = 0; i < ADDRESS_LIMIT; i++) {
            requestHttp.postMagicLink(ALLOWED_EMAIL);
        }
        assertThat(mailer.sentMails()).hasSize(ADDRESS_LIMIT);

        // FOREIGN address has its own independent counter — first ADDRESS_LIMIT requests proceed
        // (foreign address never sends mail; 202 is always silent for a foreign email)
        int mailsBefore = mailer.sentMails().size();
        for (int i = 0; i < ADDRESS_LIMIT; i++) {
            assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode())
                    .as("foreign counter is independent; request %d below its own limit", i + 1)
                    .isEqualTo(202);
        }
        assertThat(mailer.sentMails().size())
                .as("foreign requests never produce mails (not the owner address)")
                .isEqualTo(mailsBefore);

        // Both addresses are tracked in independent counter slots
        assertThat(rateLimiter.issueByAddress.size())
                .as("ALLOWED and FOREIGN each have an independent counter slot")
                .isGreaterThanOrEqualTo(2);

        // Over-limit response is byte-identical for ALLOWED and FOREIGN (I6)
        HttpResponse<String> allowedOver = requestHttp.postMagicLink(ALLOWED_EMAIL);
        HttpResponse<String> foreignOver = requestHttp.postMagicLink(FOREIGN_EMAIL);
        assertThat(allowedOver.statusCode()).isEqualTo(202);
        assertThat(foreignOver.statusCode()).isEqualTo(202);
        assertThat(allowedOver.body())
                .as("over-limit body is byte-identical for ALLOWED and FOREIGN (I6)")
                .isEqualTo(foreignOver.body());

        // Direct proof: after ADDRESS_LIMIT HTTP requests the foreign counter IS at its threshold.
        // If the counter were stuck at 1 (< ADDRESS_LIMIT=2), this call would return true.
        assertThat(rateLimiter.tryAcquireIssueByAddress(FOREIGN_EMAIL))
                .as("foreign counter reached ADDRESS_LIMIT — tryAcquire is false (over-limit)")
                .isFalse();
    }

    @Test
    void addressWindowRenewalAllowsMailAfterExpiry() throws Exception {
        requestHttp.bootstrapCsrf();
        // Exhaust address limit for ALLOWED email (ADDRESS_LIMIT mails sent)
        for (int i = 0; i < ADDRESS_LIMIT; i++) {
            assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        }
        assertThat(mailer.sentMails()).hasSize(ADDRESS_LIMIT);

        // Over limit: request drops silently
        assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails()).hasSize(ADDRESS_LIMIT).as("no new mail after limit");

        // Advance clock past the rate-limit window (token TTL = 60 min, window = 1 min)
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));

        // After window renewal, a new request issues a mail
        MagicLinkRequestTestClient freshHttp = new MagicLinkRequestTestClient(port);
        freshHttp.bootstrapCsrf();
        assertThat(freshHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails())
                .as("mail sent after address window renewal (ADDRESS_LIMIT+1 total)")
                .hasSize(ADDRESS_LIMIT + 1);
    }

    @Test
    void normalizedVariantsOfAddressShareSameCounter() throws Exception {
        requestHttp.bootstrapCsrf();
        // ADDRESS_LIMIT = 2: use two requests with mixed-case variants that normalize to the same address.
        // request 1: canonical lowercase form
        requestHttp.postMagicLink(ALLOWED_EMAIL); // → counter[owner@example.test] = 1, mail sent
        // request 2: uppercase (normalized via trim+lowercase to same address)
        requestHttp.postMagicLink(ALLOWED_EMAIL.toUpperCase()); // → counter[owner@example.test] = 2, mail sent
        assertThat(mailer.sentMails()).hasSize(2);

        int mailsBefore = mailer.sentMails().size();
        // request 3: over the shared counter's limit → silent drop
        HttpResponse<String> over = requestHttp.postMagicLink(ALLOWED_EMAIL);
        assertThat(over.statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails()).hasSize(mailsBefore)
                .as("uppercase variant shared the same counter; third request is silently dropped");
    }

    // ── KA: limits do not invalidate existing tokens ──────────────────────────

    @Test
    void requestIpLimitExhaustionDoesNotInvalidatePreviouslyIssuedToken() throws Exception {
        requestHttp.bootstrapCsrf();
        // Issue one token for the allowed address
        assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails()).hasSize(1);
        String token = mailer.sentMails().get(0).link().substring(LINK_PREFIX.length());

        // Exhaust the IP limit (IP_LIMIT slots; 1 already used)
        for (int i = 0; i < IP_LIMIT - 1; i++) {
            requestHttp.postMagicLink(FOREIGN_EMAIL);
        }
        assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode()).isEqualTo(429);

        // The confirm-IP counter was NOT touched by issue requests — confirm works without clearAll.
        // This demonstrates that the two counters are truly independent.
        confirmHttp.bootstrapSession();
        assertThat(confirmHttp.confirm(token).statusCode())
                .as("previously issued token is valid after request-IP exhaustion; confirm counter independent")
                .isEqualTo(204);
    }

    @Test
    void addressLimitExhaustionDoesNotInvalidatePreviouslyIssuedToken() throws Exception {
        requestHttp.bootstrapCsrf();
        // Issue one token via the first allowed-address request (ADDRESS_LIMIT = 2)
        assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails()).hasSize(1);
        String token = mailer.sentMails().get(0).link().substring(LINK_PREFIX.length());

        // Consume the remaining address slot(s), then hit the limit
        for (int i = 0; i < ADDRESS_LIMIT - 1; i++) {
            requestHttp.postMagicLink(ALLOWED_EMAIL);
        }
        // Over the address limit: silent 202, no new mail, no new token
        assertThat(requestHttp.postMagicLink(ALLOWED_EMAIL).statusCode()).isEqualTo(202);
        assertThat(mailer.sentMails()).hasSize(ADDRESS_LIMIT)
                .as("no mail after address limit; only ADDRESS_LIMIT mails sent in total");

        // The confirm-IP counter is untouched — previously issued token is still valid
        confirmHttp.bootstrapSession();
        assertThat(confirmHttp.confirm(token).statusCode())
                .as("address limit exhaustion does not invalidate previously issued tokens")
                .isEqualTo(204);
    }

    // ── KA: confirm IP limit → 429, token untouched ───────────────────────────

    @Test
    void confirmIpLimitYields429AndTokenRemainsUnconsumed() throws Exception {
        // Issue a valid token directly
        String token = tokenService.issue().token();

        confirmHttp.bootstrapSession();
        // Exhaust confirm IP limit (confirmIpMax = 3) with wrong tokens
        for (int i = 0; i < 3; i++) {
            int status = confirmHttp.confirm("bad-token-" + i).statusCode();
            assertThat(status).isIn(401, 429);
        }
        // 4th attempt → must be 429 (over limit), even with the valid token
        HttpResponse<String> over = confirmHttp.confirm(token);
        assertThat(over.statusCode()).isEqualTo(429);
        assertThat(over.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");

        // Token was NOT consumed
        assertThat(repository.findByTokenHash(LoginTokenCodec.sha256Hex(token)))
                .get()
                .satisfies(t -> assertThat(t.getUsedAt())
                        .as("token was not consumed on 429 (T-024 KA)")
                        .isNull());
    }

    @Test
    void confirmSucceedsAfterWindowExpiryWithSameToken() throws Exception {
        // Issue a token (TTL = 60 min, window = 1 min)
        String token = tokenService.issue().token();

        confirmHttp.bootstrapSession();
        // Exhaust confirm IP limit
        for (int i = 0; i < 3; i++) {
            confirmHttp.confirm("bad-token-" + i);
        }
        assertThat(confirmHttp.confirm(token).statusCode()).isEqualTo(429);

        // Advance clock past the rate-limit window (but token TTL is 60 min, still valid)
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));

        // Confirm in a fresh client (new CSRF cookie after clock advance)
        MagicLinkConfirmHttpClient freshClient = new MagicLinkConfirmHttpClient(port);
        freshClient.bootstrapSession();
        assertThat(freshClient.confirm(token).statusCode())
                .as("after the window expires the token (still within TTL) can be confirmed")
                .isEqualTo(204);
    }

    // ── KA: password login unaffected ─────────────────────────────────────────

    @Test
    void passwordLoginIsUnaffectedByRequestIpLimitExhaustion() throws Exception {
        requestHttp.bootstrapCsrf();
        for (int i = 0; i < IP_LIMIT; i++) {
            requestHttp.postMagicLink(FOREIGN_EMAIL);
        }
        assertThat(requestHttp.postMagicLink(FOREIGN_EMAIL).statusCode()).isEqualTo(429);

        AuthHttpClient authHttp = new AuthHttpClient(port);
        authHttp.bootstrapSession();
        assertThat(authHttp.login(AuthTestFixtures.USERNAME, AuthTestFixtures.PASSWORD).statusCode())
                .as("password login is independent of request-IP limit")
                .isEqualTo(204);
    }

    @Test
    void passwordLoginIsUnaffectedByConfirmIpLimitExhaustion() throws Exception {
        confirmHttp.bootstrapSession();
        for (int i = 0; i < CONFIRM_LIMIT; i++) {
            confirmHttp.confirm("bad-token-" + i);
        }
        assertThat(confirmHttp.confirm("another-bad").statusCode()).isEqualTo(429);

        AuthHttpClient authHttp = new AuthHttpClient(port);
        authHttp.bootstrapSession();
        assertThat(authHttp.login(AuthTestFixtures.USERNAME, AuthTestFixtures.PASSWORD).statusCode())
                .as("password login is independent of confirm-IP limit")
                .isEqualTo(204);
    }

    @Test
    void passwordLoginIsUnaffectedByAddressLimitExhaustion() throws Exception {
        requestHttp.bootstrapCsrf();
        for (int i = 0; i < ADDRESS_LIMIT; i++) {
            requestHttp.postMagicLink(ALLOWED_EMAIL);
        }
        // Over limit — silent 202
        requestHttp.postMagicLink(ALLOWED_EMAIL);

        AuthHttpClient authHttp = new AuthHttpClient(port);
        authHttp.bootstrapSession();
        assertThat(authHttp.login(AuthTestFixtures.USERNAME, AuthTestFixtures.PASSWORD).statusCode())
                .as("password login is independent of address limit")
                .isEqualTo(204);
    }

    // ── KA: gate requires LIMITER capability ─────────────────────────────────

    @Test
    void gateIsOpenWithLimiterCapabilityDeclaredByProductionConfig() throws Exception {
        // The fact that the endpoint returns 202 (or 429), not 404-from-gate,
        // demonstrates the gate is open and LIMITER capability is present.
        requestHttp.bootstrapCsrf();
        HttpResponse<String> response = requestHttp.postMagicLink(ALLOWED_EMAIL);
        assertThat(response.statusCode())
                .as("endpoint returns 202/429 (gate open), never 404 (gate closed)")
                .isIn(202, 429);
    }
}
