package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
 * bounded line buffer (consistent after normalization), transport error sanitization and log
 * safety, error events, non-2xx responses, max_tokens/refusal truncation, malformed event data,
 * cancellation via observable TCP close, and total deadline during regular data flow.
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

    // ---- Terminal state machine (F1) ----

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

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void malformedMessageStopDataSignalsError() {
        // message_stop with non-JSON data must fail even after valid end_turn.
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "NOT_VALID_JSON")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void messageStopWithNoDataSignalsError() {
        // SSE event with no data: line → data is null/empty → validation rejects it
        String body = sseEvent("content_block_delta", deltaJson("Puenta\n"))
                + sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}")
                + "event: message_stop\n\n";
        server.enqueue(new MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(body));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void messageStopWithArrayDataSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "[]")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void messageStopWithWrongTypeSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"ping\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void eventAfterMessageStopSignalsError() {
        // content_block_delta after STATE_FULLY_TERMINATED → post-terminal guard fires
        server.enqueue(sseResponse(
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}"),
                sseEvent("content_block_delta", deltaJson("Late data\n"))));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void malformedMessageDeltaSignalsError() {
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Puenta\n")),
                sseEvent("message_delta", "NOT_VALID_JSON")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void eofWithUnflushedFragmentSignalsError() {
        // content without newline, stream ends without message_stop → error (fragment not emitted)
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Nieukończona bez newline"))));

        StepVerifier.create(generator.generate(REQUEST))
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

    // ---- Bounded buffer (F3) ----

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

    @Test
    void bufferLimitAppliedAfterNormalizationWithoutNewline() {
        // "1. " prefix + 280 chars normalizes to exactly 280 code points (at limit, not over).
        // Without newline the buffer check must use normalize() — same result as the complete-line path.
        String content = "1. " + "a".repeat(280);
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson(content)),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("a".repeat(280)))
                .verifyComplete();
    }

    @Test
    void bufferLimitConsistentWithAndWithoutNewlineInSameDelta() {
        // Same normalized length whether newline is included in the delta or not.
        // "1. " + 280 chars + "\n" → normalize to 280 → at limit → emitted (not rejected).
        String content = "1. " + "a".repeat(280) + "\n";
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson(content)),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("a".repeat(280)))
                .verifyComplete();
    }

    @Test
    void bufferLimitCountsUnicodeCodePoints() {
        // "Ą" is one code point; 280 "Ą"s = 280 code points = at limit → accepted
        String content = "Ą".repeat(280);
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson(content)),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Ą".repeat(280)))
                .verifyComplete();
    }

    @Test
    void multipleCompleteLinesInOneDeltaAreEachEmitted() {
        // Multiple \n in a single delta — each line is emitted, buffer resets between them.
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("Pierwsza\nDruga\nTrzecia")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Pierwsza"))
                .expectNext(new AlternateEnding("Druga"))
                .expectNext(new AlternateEnding("Trzecia"))
                .verifyComplete();
    }

    @Test
    void largeChunkWithEmbeddedNewlineDoesNotExceedLimitAfterLineEmit() {
        // 280 "a"s + "\n" + 5 "b"s in one delta: first line is exactly at limit → emitted,
        // buffer resets to "bbbbb" which is well under limit → emitted on flush.
        String content = "a".repeat(280) + "\n" + "b".repeat(5);
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson(content)),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("a".repeat(280)))
                .expectNext(new AlternateEnding("b".repeat(5)))
                .verifyComplete();
    }

    @Test
    void bufferRawOverflowByWhitespaceSignalsError() {
        // 571 spaces: normalize → blank → skips normalize check; raw 571 > maxLen*2+10=570 → error
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson(" ".repeat(571)))));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void longNumericPrefixSplitAcrossDeltasIsPartitionIndependent() {
        // "1"*281 alone: only-digits → skip normalize check → no error
        // "1"*281 + ". Puenta\n": normalize strips prefix → "Puenta" (6 chars) → emitted
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("1".repeat(281))),
                sseEvent("content_block_delta", deltaJson(". Puenta\n")),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("Puenta"))
                .verifyComplete();
    }

    @Test
    void nonBmpEmojiAboveMaxLengthSignalsError() {
        // 281 emoji = 281 Unicode code points (but 562 UTF-16 units); 281 > 280 → error
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("😀".repeat(281) + "\n"))));

        StepVerifier.create(generator.generate(REQUEST))
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void nonBmpEmojiAtMaxLengthSucceeds() {
        // 280 emoji = 280 code points = exactly at limit → accepted
        server.enqueue(sseResponse(
                sseEvent("content_block_delta", deltaJson("😀".repeat(280))),
                sseEvent("message_delta",
                        "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"),
                sseEvent("message_stop", "{\"type\":\"message_stop\"}")));

        StepVerifier.create(generator.generate(REQUEST))
                .expectNext(new AlternateEnding("😀".repeat(280)))
                .verifyComplete();
    }

    // ---- Transport exception sanitization and log safety (F4) ----

    @Test
    void connectionFailureIsSanitizedWithoutApiKey() throws IOException {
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

    @Test
    void sanitizeTransportErrorStripsNonTrustedExceptions() {
        // External exception whose message starts with "Anthropic " must be sanitized;
        // only our own AnthropicHttpStatusError typed class is trusted.
        RuntimeException externalWithAnthropicPrefix = new RuntimeException(
                "Anthropic API key=FAKE_SECRET_XYZ");

        Throwable sanitized = AnthropicAlternateEndingsGenerator.sanitizeTransportError(
                externalWithAnthropicPrefix);

        assertThat(sanitized.getMessage()).doesNotContain("FAKE_SECRET_XYZ");
        assertExceptionChainFreeOf(sanitized, "FAKE_SECRET_XYZ");
    }

    @Test
    void sanitizedErrorAndLogsAreFreeSensitiveContent() throws IOException {
        // Verifies that a WebClientRequestException (which stores request headers including
        // the API key) is replaced by a safe error, and that no log message emitted during
        // the request (including DEBUG level) contains the API key, request text, or response.
        MockWebServer localServer = new MockWebServer();
        localServer.start();
        int port = localServer.getPort();
        localServer.shutdown();

        final String fakeApiKey = "sk-ant-api03-FAKE_SECRET_XYZ_789";
        WebClient client = WebClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
        AnthropicAlternateEndingsGenerator failingGenerator =
                new AnthropicAlternateEndingsGenerator(client, fakeApiKey,
                        new AnthropicProperties(true, "claude-haiku-5-5",
                                "http://localhost:" + port, "2023-06-01", 512),
                        280);

        Logger genLogger = (Logger) LoggerFactory.getLogger(AnthropicAlternateEndingsGenerator.class);
        ch.qos.logback.classic.Level originalLevel = genLogger.getLevel();
        genLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        genLogger.addAppender(appender);
        try {
            StepVerifier.create(failingGenerator.generate(REQUEST))
                    .consumeErrorWith(error -> {
                        assertThat(error).isNotInstanceOf(WebClientRequestException.class);
                        assertExceptionChainFreeOf(error, fakeApiKey);
                        assertExceptionChainFreeOf(error, REQUEST.intro());
                        assertExceptionChainFreeOf(error, REQUEST.originalEnding());
                    })
                    .verify();

            List<String> logMessages = new ArrayList<>();
            for (ILoggingEvent e : appender.list) {
                logMessages.add(e.getFormattedMessage());
            }
            assertThat(logMessages).noneMatch(msg -> msg.contains(fakeApiKey));
            assertThat(logMessages).noneMatch(msg -> msg.contains(REQUEST.intro()));
            assertThat(logMessages).noneMatch(msg -> msg.contains(REQUEST.originalEnding()));
        } finally {
            genLogger.setLevel(originalLevel);
            genLogger.detachAppender(appender);
        }
    }

    // ---- Cancellation (F5a — JDK HttpServer with observable close) ----

    @Test
    void cancellationPropagatesDisposalUpstream() throws InterruptedException {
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
    void cancellationThroughServiceReleasesUpstreamConnection() throws Exception {
        // JDK HttpServer emits events indefinitely. After take(1) cancels the subscription,
        // the WebClient must close the TCP connection, which the server observes as IOException.
        CountDownLatch connectionClosed = new CountDownLatch(1);

        HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        httpServer.createContext("/v1/messages", exchange -> {
            try {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                OutputStream out = exchange.getResponseBody();
                int i = 0;
                while (true) {
                    out.write(sseEvent("content_block_delta",
                            deltaJson("Propozycja " + i++ + "\n")).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    Thread.sleep(10);
                }
            } catch (IOException e) {
                connectionClosed.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        httpServer.start();

        try {
            int port = httpServer.getAddress().getPort();
            WebClient client = WebClient.builder()
                    .baseUrl("http://localhost:" + port)
                    .build();
            AnthropicProperties props = new AnthropicProperties(
                    true, "claude-haiku-5-5",
                    "http://localhost:" + port, "2023-06-01", 512);
            AnthropicAlternateEndingsGenerator gen =
                    new AnthropicAlternateEndingsGenerator(client, "test-api-key", props, 280);
            AlternateEndingsService service =
                    new AlternateEndingsService(gen, 100, 280, Duration.ofSeconds(30));

            StepVerifier.create(service.generate(REQUEST).take(1))
                    .expectNextCount(1)
                    .verifyComplete();

            assertThat(connectionClosed.await(5, TimeUnit.SECONDS))
                    .as("HTTP connection must be released after service cancellation via observable close")
                    .isTrue();
        } finally {
            httpServer.stop(1);
        }
    }

    // ---- Total deadline during regular data flow (F5b — JDK HttpServer) ----

    @Test
    void totalDeadlineThroughServiceFiresWithRegularData() throws Exception {
        // The JDK HttpServer streams one proposal every 50ms and NEVER completes on its own:
        // it loops until it detects the client has gone. Because the server never ends the
        // stream, the only thing that can terminate the flux is the service's total deadline —
        // so the Timeout below proves the deadline fired during regular data flow.
        //
        // Cleanup is asserted deterministically, without relying on wall-clock timing or a fixed
        // proposal count (which is flaky: TCP buffering lets the server keep writing for a while
        // after the peer closes). The server stops the instant a write throws IOException — it
        // checks the `disconnected` flag before each write and records the observed close in a
        // latch. We assert the connection was released (latch) before stopping the server, that
        // regular proposals arrived first, and that there was no retry.
        List<AlternateEnding> received = new CopyOnWriteArrayList<>();
        CountDownLatch serverSideClose = new CountDownLatch(1);
        AtomicBoolean disconnected = new AtomicBoolean(false);
        AtomicInteger requestCount = new AtomicInteger(0);

        HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        httpServer.createContext("/v1/messages", exchange -> {
            requestCount.incrementAndGet();
            try {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                OutputStream out = exchange.getResponseBody();
                while (!disconnected.get()) {
                    out.write(sseEvent("content_block_delta",
                            deltaJson("Propozycja\n")).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    Thread.sleep(50);
                }
            } catch (IOException e) {
                // Client disconnected after the deadline — stop sending immediately.
                disconnected.set(true);
                serverSideClose.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        httpServer.start();

        try {
            int port = httpServer.getAddress().getPort();
            WebClient client = WebClient.builder()
                    .baseUrl("http://localhost:" + port)
                    .build();
            AnthropicProperties props = new AnthropicProperties(
                    true, "claude-haiku-5-5",
                    "http://localhost:" + port, "2023-06-01", 512);
            AnthropicAlternateEndingsGenerator gen =
                    new AnthropicAlternateEndingsGenerator(client, "test-api-key", props, 280);
            AlternateEndingsService service =
                    new AlternateEndingsService(gen, 20, 280, Duration.ofMillis(400));

            StepVerifier.create(service.generate(REQUEST).doOnNext(received::add))
                    .thenConsumeWhile(ignored -> true)
                    .expectError(AlternateEndingsException.Timeout.class)
                    .verify(Duration.ofSeconds(10));

            assertThat(serverSideClose.await(5, TimeUnit.SECONDS))
                    .as("upstream HTTP connection must be released after the deadline "
                            + "(server's write observes IOException)")
                    .isTrue();
            assertThat(received)
                    .as("regular proposals must arrive before the total deadline fires")
                    .isNotEmpty();
            assertThat(requestCount.get())
                    .as("no retry after the deadline timeout")
                    .isEqualTo(1);
        } finally {
            httpServer.stop(1);
        }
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
        assertThat(body).contains("\"thinking\":{\"type\":\"adaptive\"}");
        assertThat(body).contains("\"output_config\":{\"effort\":\"high\"}");
    }

    // ---- normalize helper (F6) ----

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
        assertThat(AnthropicAlternateEndingsGenerator.normalize("100 lat później nadal czekał."))
                .isEqualTo("100 lat później nadal czekał.");
        assertThat(AnthropicAlternateEndingsGenerator.normalize("1 Propozycja"))
                .isEqualTo("1 Propozycja");
    }

    @Test
    void normalizePreservesDecimalNumbers() {
        // "3.14" has no whitespace after the dot → not a list item → preserved
        assertThat(AnthropicAlternateEndingsGenerator.normalize("3.14 to liczba Pi"))
                .isEqualTo("3.14 to liczba Pi");
        // "3." followed by a space IS a list item → stripped
        assertThat(AnthropicAlternateEndingsGenerator.normalize("3. Puenta"))
                .isEqualTo("Puenta");
        assertThat(AnthropicAlternateEndingsGenerator.normalize("2.71 to stała Eulera"))
                .isEqualTo("2.71 to stała Eulera");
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
