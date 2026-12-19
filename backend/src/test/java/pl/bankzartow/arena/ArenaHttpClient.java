package pl.bankzartow.arena;

import com.jayway.jsonpath.JsonPath;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Thin HTTP client for Arena integration tests. Keeps a cookie jar so the session and
 * CSRF cookies persist across calls, mirroring how the SPA talks to the backend.
 */
final class ArenaHttpClient {

    private final String baseUrl;
    private final CookieManager cookieManager = new CookieManager();
    private final HttpClient client;

    ArenaHttpClient(int port) {
        this.baseUrl = "http://localhost:" + port;
        this.client = HttpClient.newBuilder()
                .proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(cookieManager)
                .build();
    }

    void loginViaMagicLink(String token) throws Exception {
        get("/api/auth/session");
        String body = "{\"token\":\"" + token + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/magic-link/confirm"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrfToken())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 204) {
            throw new IllegalStateException("test magic-link login failed: " + response.statusCode());
        }
        get("/api/auth/session");
    }

    HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> postJson(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrfToken())
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Starts a generation for the given joke, drains the SSE stream to completion, and
     * returns the list of {@code candidateId} values from "proposal" events.
     */
    List<Long> collectSseProposalCandidateIds(long jokeId) throws Exception {
        String generationId = startGenerationId(jokeId);
        String streamPath = "/api/jokes/" + jokeId + "/alternate-endings/stream?generationId=" + generationId;
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + streamPath))
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        List<Long> ids = new ArrayList<>();
        for (String line : response.body().split("\\r?\\n")) {
            if (line.startsWith("data:")) {
                String data = line.substring(5).trim();
                if (!data.isEmpty()) {
                    try {
                        Number id = JsonPath.read(data, "$.candidateId");
                        if (id != null) ids.add(id.longValue());
                    } catch (Exception ignored) {
                        // non-proposal events have no candidateId
                    }
                }
            }
        }
        return ids;
    }

    private String startGenerationId(long jokeId) throws Exception {
        String path = "/api/jokes/" + jokeId + "/alternate-endings/start";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrfToken())
                .POST(HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("startGeneration failed: " + response.statusCode()
                    + " " + response.body());
        }
        return JsonPath.read(response.body(), "$.generationId");
    }

    HttpResponse<String> postJsonWithoutCsrf(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String csrfToken() {
        for (HttpCookie cookie : cookieManager.getCookieStore().getCookies()) {
            if ("XSRF-TOKEN".equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
