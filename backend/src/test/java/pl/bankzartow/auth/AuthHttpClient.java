package pl.bankzartow.auth;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Thin HTTP client for the auth integration tests. It keeps a cookie jar (so the
 * session and CSRF cookies persist across calls) and mirrors how the single-page
 * app talks to the backend: read the {@code XSRF-TOKEN} cookie and echo it in the
 * {@code X-XSRF-TOKEN} header on state-changing requests.
 *
 * <p>Authenticates via magic-link confirmation: call {@link #bootstrapSession()} to
 * obtain the CSRF cookie, then {@link #confirmMagicLink(String)} with a token issued
 * by {@link LoginTokenService}.
 */
final class AuthHttpClient {

    private final String baseUrl;
    private final CookieManager cookieManager = new CookieManager();
    private final HttpClient client;

    AuthHttpClient(int port) {
        this.baseUrl = "http://localhost:" + port;
        this.client = HttpClient.newBuilder()
                .proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(cookieManager)
                .build();
    }

    HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** Performs the public session bootstrap so the {@code XSRF-TOKEN} cookie is set. */
    HttpResponse<String> bootstrapSession() throws Exception {
        return get("/api/auth/session");
    }

    /**
     * Confirms a magic-link token with the CSRF header, establishing an authenticated
     * session. The caller must have called {@link #bootstrapSession()} first so the
     * CSRF cookie is set. Use {@link LoginTokenService#issue()} to obtain the token.
     */
    HttpResponse<String> confirmMagicLink(String token) throws Exception {
        String body = "{\"token\":\"" + token + "\"}";
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/magic-link/confirm"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        String csrf = csrfToken();
        if (csrf != null) {
            builder.header("X-XSRF-TOKEN", csrf);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /**
     * POSTs to the removed form-login endpoint. Password authentication was removed
     * by decision D-ML5; this method is retained to verify the negative case
     * ("POST /api/auth/login does not authenticate even when old ENV is present").
     */
    HttpResponse<String> postFormLogin(String username, String password) throws Exception {
        String body = "username=" + java.net.URLEncoder.encode(username, java.nio.charset.StandardCharsets.UTF_8)
                + "&password=" + java.net.URLEncoder.encode(password, java.nio.charset.StandardCharsets.UTF_8);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        String csrf = csrfToken();
        if (csrf != null) {
            builder.header("X-XSRF-TOKEN", csrf);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> logout() throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/logout"))
                .POST(HttpRequest.BodyPublishers.noBody());
        String token = csrfToken();
        if (token != null) {
            builder.header("X-XSRF-TOKEN", token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    String csrfToken() {
        return cookieValue("XSRF-TOKEN");
    }

    /** The current session id held in the cookie jar, or {@code null} if none. */
    String sessionId() {
        return cookieValue("JSESSIONID");
    }

    private String cookieValue(String name) {
        for (HttpCookie cookie : cookieManager.getCookieStore().getCookies()) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Sends a GET with an explicit {@code JSESSIONID} cookie from a fresh client that
     * has no cookie jar of its own. This replays a captured session id directly,
     * bypassing any client-side cookie handling, so a 401 proves the server itself
     * invalidated the session rather than merely that the cookie was dropped.
     */
    static HttpResponse<String> getReplayingSession(int port, String path, String sessionId)
            throws Exception {
        HttpClient independent = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Cookie", "JSESSIONID=" + sessionId)
                .GET()
                .build();
        return independent.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
