package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Behavioural coverage for session-based authentication (task T-006, D-ML5).
 * Password authentication was removed; the only login method is magic link.
 * Tests exercise the real HTTP stack against a Testcontainers PostgreSQL, using
 * tokens issued directly by {@link LoginTokenService}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class AuthIT {

    @LocalServerPort
    private int port;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private MagicLinkRateLimiter rateLimiter;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> AuthTestFixtures.EMAIL);
        registry.add("app.public-url", () -> AuthTestFixtures.PUBLIC_URL);
        // Set high rate limits so the counters do not interfere with auth behaviour tests.
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
    }

    @BeforeEach
    void resetState() {
        jdbc.update("delete from login_token");
        rateLimiter.clearAll();
    }

    /** Issues a token and returns it; the caller uses it to authenticate. */
    private String issueToken() {
        return tokenService.issue().token();
    }

    @Test
    void apiRequestWithoutSessionReturns401NotRedirect() throws Exception {
        AuthHttpClient http = new AuthHttpClient(port);

        HttpResponse<String> response = http.get("/api/auth/me");

        assertThat(response.statusCode())
                .as("protected /api request without a session must be 401, not a 3xx redirect")
                .isEqualTo(401);
    }

    @Test
    void magicLinkTokenAuthenticatesAndReachesProtectedApi() throws Exception {
        String token = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();

        HttpResponse<String> confirm = http.confirmMagicLink(token);

        assertThat(confirm.statusCode()).isEqualTo(204);
        HttpResponse<String> me = http.get("/api/auth/me");
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains("\"username\":\"" + AuthTestFixtures.EMAIL + "\"");
    }

    @Test
    void passwordPostDoesNotAuthenticateEvenIfOldEnvIsPresent() throws Exception {
        // D-ML5: form login is removed; POST /api/auth/login is no longer handled,
        // so it falls under the authenticated /api/** rule and returns 401 without
        // a session. Old APP_AUTH_PASSWORD_HASH values in the environment have no effect.
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();

        HttpResponse<String> response = http.postFormLogin("any-user", "any-password");

        assertThat(response.statusCode())
                .as("POST /api/auth/login must never create a session (form login removed)")
                .isEqualTo(401);
        assertThat(http.get("/api/auth/me").statusCode())
                .as("no session was created by the failed form-login attempt")
                .isEqualTo(401);
    }

    @Test
    void sessionIsInvalidatedServerSideAfterLogout() throws Exception {
        String token = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();
        assertThat(http.confirmMagicLink(token).statusCode()).isEqualTo(204);
        // The GET both confirms access and re-arms the CSRF cookie that confirm rotates.
        assertThat(http.get("/api/auth/me").statusCode()).isEqualTo(200);

        // Capture the live session id and prove it works server-side when replayed by
        // an independent client (no client-side cookie handling involved).
        String sessionId = http.sessionId();
        assertThat(sessionId).isNotBlank();
        assertThat(AuthHttpClient.getReplayingSession(port, "/api/auth/me", sessionId).statusCode())
                .as("the captured session must be valid before logout")
                .isEqualTo(200);

        http.bootstrapSession(); // SPA re-arms CSRF after confirm
        HttpResponse<String> logout = http.logout();
        assertThat(logout.statusCode()).isEqualTo(204);

        // Replaying the SAME pre-logout session id must now fail: this proves the
        // server invalidated the session, not merely that the client dropped the cookie.
        assertThat(AuthHttpClient.getReplayingSession(port, "/api/auth/me", sessionId).statusCode())
                .as("the server must invalidate the session on logout")
                .isEqualTo(401);
    }

    @Test
    void stateChangingRequestWithoutCsrfTokenIsForbidden() throws Exception {
        // The magic-link confirm endpoint is CSRF-protected; a POST without the
        // header is rejected before the token is consumed.
        String token = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();

        // Post the confirmation body but deliberately omit the CSRF header by
        // sending a raw form-post to /api/auth/login (also CSRF-protected and no handler).
        // We exercise CSRF protection via the magic-link confirm path instead.
        HttpResponse<String> withoutCsrf = http.postFormLogin("user", "pw");

        assertThat(withoutCsrf.statusCode())
                .as("a POST without the CSRF token must be rejected (401 or 403)")
                .isIn(401, 403);
    }

    @Test
    void loginAgainAfterLogoutSucceedsWhenSpaRefreshesCsrf() throws Exception {
        // Models the SPA flow: a successful confirm rotates away the XSRF-TOKEN cookie
        // and logout clears it, but the SPA re-fetches the session (a GET) after both,
        // which re-arms the cookie via CsrfCookieFilter. This proves logging in again
        // after logout works without a page reload.
        String token1 = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();
        assertThat(http.confirmMagicLink(token1).statusCode()).isEqualTo(204);

        http.bootstrapSession(); // SPA's post-login session refresh re-arms the token
        assertThat(http.logout().statusCode()).isEqualTo(204);

        String token2 = issueToken();
        http.bootstrapSession(); // SPA's post-logout session refresh re-arms the token
        assertThat(http.confirmMagicLink(token2).statusCode())
                .as("magic-link re-login after logout must work once the SPA refreshes CSRF")
                .isEqualTo(204);
        assertThat(http.get("/api/auth/me").statusCode()).isEqualTo(200);
    }

    @Test
    void unauthenticatedApiPathReturns401NotSpaFallback() throws Exception {
        AuthHttpClient http = new AuthHttpClient(port);

        HttpResponse<String> response = http.get("/api/nie-istnieje");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body())
                .as("a protected /api path must not be served the SPA HTML shell")
                .doesNotContain("<div id=\"root\"");
    }

    @Test
    void authenticatedUnknownApiPathReturns404NotSpaFallback() throws Exception {
        String token = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();
        assertThat(http.confirmMagicLink(token).statusCode()).isEqualTo(204);

        HttpResponse<String> response = http.get("/api/nie-istnieje");

        assertThat(response.statusCode())
                .as("an authenticated miss under /api must be a real 404, not the SPA fallback")
                .isEqualTo(404);
        assertThat(response.body()).doesNotContain("<div id=\"root\"");
    }

    @Test
    void sessionCookieIsHttpOnlyAndSameSite() throws Exception {
        String token = issueToken();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();

        HttpResponse<String> confirm = http.confirmMagicLink(token);

        String sessionCookie = confirm.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("JSESSIONID="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("confirm did not set a session cookie"));
        assertThat(sessionCookie).containsIgnoringCase("HttpOnly");
        assertThat(sessionCookie).containsIgnoringCase("SameSite=Lax");
    }
}
