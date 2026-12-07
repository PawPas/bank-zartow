package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.test.StepVerifier;

/**
 * Unit tests for {@link AnthropicAlternateEndingsGenerator} using a stub HTTP server
 * ({@link MockWebServer}). No real Anthropic API is called; no secrets are read from the
 * environment.
 *
 * <p>Coverage: SSE event types, arbitrary chunk boundaries, proposal assembly, numbered-list
 * stripping, terminal state machine (message_stop + accepted stop_reason required for success),
 * bounded line buffer, transport error sanitization, error events, non-2xx responses,
 * max_tokens/refusal truncation, malformed event data, cancellation and timeout via service.
 */
class AnthropicAlternateEndingsGeneratorTest {

    private MockWebServer server;
    private AnthropicAlternateEndingsGenerator generator;

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        int port = server.getPort();
        AnthropicProperties props = new AnthropicProperties(
                true, "claude-haiku-5-5",
                "http://localhost:" + port,
                "2023-06-01", 512);
        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
        generator = new AnthropicAlternateEndingsGenerator(webClient, "test-api-key", props, 280);
    }

    @AfterEach
    void tearDown() throws IOException {
        if (server != null) {
            server.shutdown();
        }
    }

    // ---- Normal flow ----

    @Test
    void emitsProposalsFromContentBlockDeltaEvents() {
        server.enqueue(sseResponse(
                sseEvent("message_start", "{\"type\":\"message_start\",\"message\":{}}"),
                sseEvent("content_block_start",
                        "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}"),
                sseEvent("ping", "{\"type\":\"ping\"}"),
                sseEvent("content_block_delta", deltaJson("Propozycja pierwsza\n")),
                sseEvent("content_block_delta", deltaJson("Propozycja druga\n")),
                sseEvent("content_block_delta", deltaJson("Propozycja trzecia")),
                sseEvent("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Propozycja pierwsza"))
                .expectNext(new AlternateEnding("Propozycja druga"))
                .expectNext(new AlternateEnding("Propozycja trzecia"))
                .verifyComplete();
    }

    @Test
    void assemblesProposalFromMultipleTokens() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Pro")),
                sseEvent("content_block_delta", deltaJson("po")),
                sseEvent("content_block_delta", deltaJson("zycja\n")),
                sseEvent("content_block_delta", deltaJson("Dru")),
                sseEvent("content_block_delta", deltaJson("ga")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Propozycja"))
                .expectNext(new AlternateEnding("Druga"))
                .verifyComplete();
    }

    @Test
    void emitsLastProposalWithoutTrailingNewlineOnFlush() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Pierwsza\n")),
                sseEvent("content_block_delta", deltaJson("Ostatnia bez nowej linii")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Pierwsza"))
                .expectNext(new AlternateEnding("Ostatnia bez nowej linii"))
                .verifyComplete();
    }

    @Test
    void stripsLeadingNumberingFromProposals() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("1. Puenta pierwsza\n")),
                sseEvent("content_block_delta", deltaJson("2) Puenta druga\n")),
                sseEvent("content_block_delta", deltaJson("3. Puenta trzecia")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta pierwsza"))
                .expectNext(new AlternateEnding("Puenta druga"))
                .expectNext(new AlternateEnding("Puenta trzecia"))
                .verifyComplete();
    }

    @Test
    void pingAndOtherIgnoredEventsDoNotProduceProposals() {
        server.enqueue(sseResponse(
                sseEvent("ping", "{\"type\":\"ping\"}"),
                sseEvent("message_start", "{\"type\":\"message_start\"}"),
                sseEvent("content_block_start",
                        "{\"type\":\"content_block_start\",\"index\":0}"),
                sseEvent("content_block_delta", deltaJson("Jedyna puenta")),
                sseEvent("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Jedyna puenta"))
                .verifyComplete();
    }

    @Test
    void handlesArbitraryChunksSplittingUtf8Delta() {
        // Build SSE body with Polish UTF-8 characters then deliver in 20-byte chunks to verify
        // that the codec correctly reassembles SSE events that span multiple network chunks.
        String body = sseEvent("content_block_delta", deltaJson("Żółw się śpieszy\n"))
                + sseEvent("content_block_delta", deltaJson("Na nic to"))
                + sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}")
                + sseEvent("message_stop", "{\"type\":\"message_stop\"}");
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setChunkedBody(body, 20));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Żółw się śpieszy"))
                .expectNext(new AlternateEnding("Na nic to"))
                .verifyComplete();
    }

    // ---- Terminal state machine (Finding 1) ----

    @Test
    void emptyStreamSignalsError() {
        server.enqueue(new MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(""));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void eofAfterContentWithoutMessageStopSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Częściowa\n"))));
        // no message_delta(end_turn), no message_stop

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Częściowa"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void eofWithEndTurnButNoMessageStopSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}")));
        // message_delta(end_turn) present but no message_stop

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void refusalStopReasonSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"refusal\"}}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void modelContextWindowExceededSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"model_context_window_exceeded\"}}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    // ---- Error handling ----

    @Test
    void signalsErrorOnSseErrorEvent() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Częściowa\n")),
                sseEvent("error",
                        "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"overloaded\"}}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Częściowa"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void signalsErrorOnHttp429RateLimitExceeded() {
        server.enqueue(new MockResponse().setResponseCode(429)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"error\":{\"type\":\"rate_limit_error\"}}"));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError()
                .verify();
    }

    @Test
    void signalsErrorOnHttp400WorkspaceLimitExceeded() {
        server.enqueue(new MockResponse().setResponseCode(400)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"error\":{\"type\":\"invalid_request_error\"}}"));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError()
                .verify();
    }

    @Test
    void signalsErrorOnMaxTokensTruncation() {
        // stop_reason=max_tokens means the model was cut off — output is unreliable
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Urwana\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"max_tokens\"},\"usage\":{}}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Urwana"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void signalsErrorOnMalformedEventData() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", "NOT_VALID_JSON")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    // ---- Bounded buffer (Finding 3) ----

    @Test
    void bufferAccumulationBeyondMaxLengthSignalsError() {
        // 29 tokens of 10 ASCII chars = 290 code points with no newline — exceeds maxLineLength=280
        StringBuilder events = new StringBuilder();
        for (int i = 0; i < 29; i++) {
            events.append(sseEvent("content_block_delta", deltaJson("abcdefghij")));
        }
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(events.toString()));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    // ---- Transport exception sanitization (Finding 4) ----

    @Test
    void connectionFailureIsSanitizedWithoutApiKey() throws IOException {
        // Start and immediately shut down a local server so the WebClient cannot connect
        MockWebServer localServer = new MockWebServer();
        localServer.start();
        int port = localServer.getPort();
        localServer.shutdown();

        WebClient client = WebClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
        AnthropicAlternateEndingsGenerator failingGenerator =
                new AnthropicAlternateEndingsGenerator(client, "SECRET_KEY",
                        new AnthropicProperties(true, "claude-haiku-5-5",
                                "http://localhost:" + port, "2023-06-01", 512),
                        280);

        StepVerifier.create(failingGenerator.generate(REQUEST))
                .consumeErrorWith(error -> {
                    assertThat(error).isNotInstanceOf(WebClientRequestException.class);
                    assertExceptionChainFreeOf(error, "SECRET_KEY");
                })
                .verify();
    }

    // ---- Cancellation ----

    @Test
    void cancellationPropagatesDisposalUpstream() throws InterruptedException {
        // Build a large body (many events) so the server is busy sending when cancel fires.
        // take(1) cancels the upstream after the first proposal — no retry, no second request.
        StringBuilder body = new StringBuilder();
        body.append(sseEvent("content_block_delta", deltaJson("Pierwsza\n")));
        for (int i = 0; i < 100; i++) {
            body.append(sseEvent("content_block_delta", deltaJson("Extra " + i + "\n")));
        }
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setChunkedBody(body.toString(), 512));

        StepVerifier.create(generator.generate(REQUEST).take(1))
                .expectNextCount(1)
                .verifyComplete();

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getPath()).isEqualTo("/v1/messages");
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void cancellationThroughServiceReleasesUpstreamConnection() {
        // Large throttled body — server is still sending when take(1) fires cancellation
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            body.append(sseEvent("content_block_delta", deltaJson("Propozycja " + i + "\n")));
        }
        body.append(sseEvent("message_delta",
                "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"));
        body.append(sseEvent("message_stop", "{\"type\":\"message_stop\"}"));
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .throttleBody(4096, 100, TimeUnit.MILLISECONDS)
                .setBody(body.toString()));

        AlternateEndingsService service = new AlternateEndingsService(
                generator, 100, 280, Duration.ofSeconds(30));

        StepVerifier.create(service.generate(REQUEST).take(1))
                .expectNextCount(1)
                .verifyComplete();

        // Only one HTTP request — no retry after cancellation
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void totalDeadlineThroughServiceFiresWithRegularData() {
        // Server throttled to 1 byte/100ms — first SSE event takes many seconds to arrive
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            body.append(sseEvent("content_block_delta", deltaJson("Propozycja " + i + "\n")));
        }
        body.append(sseEvent("message_delta",
                "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"));
        body.append(sseEvent("message_stop", "{\"type\":\"message_stop\"}"));
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .throttleBody(1, 100, TimeUnit.MILLISECONDS)
                .setBody(body.toString()));

        // 400ms total timeout — fires before first SSE event arrives (~24 bytes at 1 byte/100ms)
        AlternateEndingsService service = new AlternateEndingsService(
                generator, 50, 280, Duration.ofMillis(400));

        StepVerifier.create(service.generate(REQUEST))
                .thenConsumeWhile(ignored -> true)
                .expectError(AlternateEndingsException.Timeout.class)
                .verify(Duration.ofSeconds(10));
    }

    // ---- Request format ----

    @Test
    void requestIncludesRequiredHeadersAndStreamFlag() throws Exception {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Ok\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST)).expectNextCount(1).verifyComplete();

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getMethod()).isEqualTo("POST");
        assertThat(recorded.getPath()).isEqualTo("/v1/messages");
        assertThat(recorded.getHeader("x-api-key")).isEqualTo("test-api-key");
        assertThat(recorded.getHeader("anthropic-version")).isEqualTo("2023-06-01");

        String body = recorded.getBody().readString(StandardCharsets.UTF_8);
        assertThat(body).contains("\"stream\":true");
        assertThat(body).contains("\"model\":\"claude-haiku-5-5\"");
        assertThat(body).contains("\"max_tokens\"");
    }

    // ---- normalize helper ----

    @Test
    void normalizeStripsLeadingNumberingAndWhitespace() {
        assertThat(AnthropicAlternateEndingsGenerator.normalize("1. Puenta")).isEqualTo("Puenta");
        assertThat(AnthropicAlternateEndingsGenerator.normalize("2) Puenta")).isEqualTo("Puenta");
        // digit + space only (no . or )) — must NOT be stripped
        assertThat(AnthropicAlternateEndingsGenerator.normalize("  3 Puenta  ")).isEqualTo("3 Puenta");
        assertThat(AnthropicAlternateEndingsGenerator.normalize("Bez numeru")).isEqualTo("Bez numeru");
    }

    @Test
    void normalizePreservesNumberStartingContent() {
        // "100 lat" starts with a number but has no punctuation after the digits — must be preserved
        assertThat(AnthropicAlternateEndingsGenerator.normalize("100 lat później nadal czekał."))
                .isEqualTo("100 lat później nadal czekał.");
        assertThat(AnthropicAlternateEndingsGenerator.normalize("1 Propozycja"))
                .isEqualTo("1 Propozycja");
    }

    // ---- Wire format helpers ----

    private static MockResponse sseResponse(String... events) {
        StringBuilder body = new StringBuilder();
        for (String event : events) {
            body.append(event);
        }
        return new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(body.toString());
    }

    private static String sseEvent(String eventName, String data) {
        return "event: " + eventName + "\ndata: " + data + "\n\n";
    }

    private static String deltaJson(String text) {
        String escaped = text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
        return "{\"type\":\"content_block_delta\",\"index\":0,"
                + "\"delta\":{\"type\":\"text_delta\",\"text\":\"" + escaped + "\"}}";
    }

    private static void assertExceptionChainFreeOf(Throwable error, String sensitive) {
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null) {
                assertThat(current.getMessage())
                        .as("exception chain must not expose sensitive string")
                        .doesNotContain(sensitive);
            }
            current = current.getCause();
        }
    }
}
