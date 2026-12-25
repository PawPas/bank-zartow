package pl.bankzartow.post;

import com.jayway.jsonpath.JsonPath;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Test HTTP client for SSE integration tests. Handles login (session cookie) and opens
 * a streaming SSE connection backed by a background reader thread. Blocking waits use
 * queue poll (never Thread.sleep) so tests are event-driven, not time-based.
 */
final class SseTestClient {

    /** A parsed SSE event (event name + raw data string). */
    record SseEvent(String name, String data) {}

    private final String baseUrl;
    private final CookieManager cookieManager = new CookieManager();
    private final HttpClient httpClient;

    SseTestClient(int port) {
        this.baseUrl = "http://localhost:" + port;
        this.httpClient = HttpClient.newBuilder()
                .proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(cookieManager)
                .build();
    }

    /**
     * Confirms a magic-link token, establishing an authenticated session. The token must
     * be obtained by calling {@link pl.bankzartow.auth.LoginTokenService#issue()}.
     */
    void loginViaMagicLink(String token) throws Exception {
        get("/api/auth/session"); // sets XSRF-TOKEN cookie
        String body = "{\"token\":\"" + token + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/magic-link/confirm"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrfToken())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 204) {
            throw new IllegalStateException("test magic-link login failed with status " + response.statusCode());
        }
        get("/api/auth/session"); // re-arm CSRF cookie rotated by confirm
    }

    /** Plain GET returning the full response (non-streaming). */
    HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** POST with JSON body and CSRF token header; returns the full response. */
    HttpResponse<String> post(String path, String jsonBody) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        String csrf = csrfToken();
        if (csrf != null) {
            builder.header("X-XSRF-TOKEN", csrf);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /**
     * POSTs to {@code POST /api/jokes/{jokeId}/alternate-endings/start} and returns
     * the {@code generationId} from the JSON response body.
     */
    String startGeneration(long jokeId) throws Exception {
        HttpResponse<String> response = post(
                "/api/jokes/" + jokeId + "/alternate-endings/start", "{}");
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "startGeneration failed with status " + response.statusCode()
                            + ": " + response.body());
        }
        return JsonPath.read(response.body(), "$.generationId");
    }

    /**
     * POSTs with an explicit {@code version} field and returns the HTTP status code.
     * Does not throw on non-200 so callers can assert on the status directly.
     */
    int startGenerationExpectingStatus(long jokeId, long version) throws Exception {
        HttpResponse<String> response = post(
                "/api/jokes/" + jokeId + "/alternate-endings/start",
                "{\"version\":" + version + "}");
        return response.statusCode();
    }

    /**
     * POSTs with an explicit {@code version} field and returns the generationId.
     * Throws if the response is not 200.
     */
    String startGenerationWithVersion(long jokeId, long version) throws Exception {
        HttpResponse<String> response = post(
                "/api/jokes/" + jokeId + "/alternate-endings/start",
                "{\"version\":" + version + "}");
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "startGenerationWithVersion failed with status " + response.statusCode()
                            + ": " + response.body());
        }
        return JsonPath.read(response.body(), "$.generationId");
    }

    /** Opens SSE stream for an existing generation job. */
    SseStream openStream(long jokeId, String generationId) throws Exception {
        return openSseStream("/api/jokes/" + jokeId
                + "/alternate-endings/stream?generationId=" + generationId);
    }

    /**
     * Opens a streaming SSE connection and returns a {@link SseStream} handle. The caller
     * must close the handle to release the connection.
     *
     * <p>The underlying request is sent with the session cookie but no CSRF token (GET is
     * idempotent and not CSRF-protected). Call {@link SseStream#poll} to retrieve events
     * as they arrive — it blocks until an event is ready or the timeout expires.
     */
    SseStream openSseStream(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<InputStream> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofInputStream());
        return new SseStream(response.statusCode(), response.headers()
                .firstValue("Content-Type").orElse(""), response.body());
    }

    private String csrfToken() {
        for (HttpCookie cookie : cookieManager.getCookieStore().getCookies()) {
            if ("XSRF-TOKEN".equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------

    /**
     * Handle to a live SSE connection. Backed by a virtual-thread reader that parses
     * the SSE wire format and enqueues events. Close to simulate client disconnect.
     */
    static final class SseStream implements AutoCloseable {

        private static final SseEvent END_SENTINEL = new SseEvent("__end__", "");

        final int statusCode;
        final String contentType;
        private final InputStream inputStream;
        private final LinkedBlockingQueue<SseEvent> queue = new LinkedBlockingQueue<>();
        private final CountDownLatch streamEndedLatch = new CountDownLatch(1);

        SseStream(int statusCode, String contentType, InputStream inputStream) {
            this.statusCode = statusCode;
            this.contentType = contentType;
            this.inputStream = inputStream;
            Thread.startVirtualThread(() -> {
                readEvents(inputStream, queue);
                queue.add(END_SENTINEL); // wake up any blocking poll
                streamEndedLatch.countDown();
            });
        }

        /**
         * Returns the next SSE event, waiting up to {@code timeout}. Returns {@code null}
         * if the timeout expires or the stream ended without a pending event.
         */
        SseEvent poll(Duration timeout) throws InterruptedException {
            SseEvent event = queue.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (event == END_SENTINEL) {
                queue.add(END_SENTINEL); // keep sentinel for subsequent polls
                return null;
            }
            return event;
        }

        /** Blocks until the server closes the stream, up to {@code timeout}. */
        boolean waitForEnd(Duration timeout) throws InterruptedException {
            return streamEndedLatch.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
        }

        /** Closes the connection (simulates client disconnect). */
        @Override
        public void close() throws IOException {
            inputStream.close();
        }

        private static void readEvents(InputStream in, LinkedBlockingQueue<SseEvent> queue) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String eventName = null;
                String pendingComment = null;
                StringBuilder dataBuilder = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("event:")) {
                        eventName = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        if (!dataBuilder.isEmpty()) {
                            dataBuilder.append('\n');
                        }
                        dataBuilder.append(line.substring(5).trim());
                    } else if (line.startsWith(":")) {
                        pendingComment = line.substring(1).trim();
                    } else if (line.isEmpty()) {
                        if (!dataBuilder.isEmpty() || eventName != null) {
                            queue.put(new SseEvent(eventName, dataBuilder.toString()));
                            eventName = null;
                            dataBuilder.setLength(0);
                            pendingComment = null;
                        } else if (pendingComment != null) {
                            // SSE comment-only dispatch (heartbeat): name=null, data=comment text
                            queue.put(new SseEvent(null, pendingComment));
                            pendingComment = null;
                        }
                    }
                }
            } catch (IOException e) {
                // Stream closed (by close() or server completion) — stop reading.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
