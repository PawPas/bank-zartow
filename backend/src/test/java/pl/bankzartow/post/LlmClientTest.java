package pl.bankzartow.post;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link LlmClient} using MockWebServer.
 * No real Anthropic API is called; no secrets are read from the environment.
 */
class LlmClientTest {

    private MockWebServer server;
    private LlmClient client;

    private static final String MODEL = "claude-haiku-5-5";
    private static final String API_VERSION = "2023-06-01";
    private static final String API_KEY = "test-key";

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:" + server.getPort())
                .build();
        LlmCallTelemetryService noOpTelemetry = Mockito.mock(LlmCallTelemetryService.class);
        client = new LlmClient(webClient, API_KEY, MODEL, API_VERSION, noOpTelemetry);
    }

    @AfterEach
    void tearDown() throws IOException {
        if (server != null) {
            server.shutdown();
        }
    }

    // ---- Helper ----

    private static String anthropicResponse(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"" + escaped + "\"}],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";
    }

    // ---- Happy path ----

    @Test
    void callExtractsTextFromSuccessResponse() {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("Hello from LLM")));

        StepVerifier.create(client.call("writer", "writer/v1", "system", "user", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectNext("Hello from LLM")
                .verifyComplete();
    }

    @Test
    void callIncludesApiKeyAndVersionHeaders() throws Exception {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("ok")));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 500, LlmClient.ThinkingConfig.disabled()))
                .expectNextCount(1)
                .verifyComplete();

        okhttp3.mockwebserver.RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getHeader("x-api-key")).isEqualTo(API_KEY);
        assertThat(recorded.getHeader("anthropic-version")).isEqualTo(API_VERSION);
        assertThat(recorded.getMethod()).isEqualTo("POST");
        assertThat(recorded.getPath()).isEqualTo("/v1/messages");
    }

    @Test
    void callIncludesStreamFalseInBody() throws Exception {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("ok")));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 500, LlmClient.ThinkingConfig.disabled()))
                .expectNextCount(1)
                .verifyComplete();

        okhttp3.mockwebserver.RecordedRequest recorded = server.takeRequest();
        String body = recorded.getBody().readString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("\"stream\":false");
        assertThat(body).contains("\"model\":\"" + MODEL + "\"");
    }

    @Test
    void callWithThinkingIncludesThinkingParams() throws Exception {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("ok")));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 8000, LlmClient.ThinkingConfig.highEffort()))
                .expectNextCount(1)
                .verifyComplete();

        okhttp3.mockwebserver.RecordedRequest recorded = server.takeRequest();
        String body = recorded.getBody().readString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("\"thinking\"");
        assertThat(body).contains("\"output_config\"");
        assertThat(body).contains("\"effort\":\"high\"");
    }

    @Test
    void callWithThinkingDisabledOmitsThinkingParams() throws Exception {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("ok")));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 4000, LlmClient.ThinkingConfig.disabled()))
                .expectNextCount(1)
                .verifyComplete();

        okhttp3.mockwebserver.RecordedRequest recorded = server.takeRequest();
        String body = recorded.getBody().readString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("\"thinking\"");
        assertThat(body).doesNotContain("\"output_config\"");
    }

    // ---- Error cases ----

    @Test
    void callFailsOnHttp429() {
        server.enqueue(new MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"error\":{\"type\":\"rate_limit_error\"}}"));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectErrorMatches(e -> e instanceof LlmClient.LlmCallException)
                .verify();
    }

    @Test
    void callFailsOnHttp400() {
        server.enqueue(new MockResponse()
                .setResponseCode(400)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"error\":{\"type\":\"invalid_request_error\"}}"));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectErrorMatches(e -> e instanceof LlmClient.LlmCallException)
                .verify();
    }

    @Test
    void callFailsOnMalformedJsonResponse() {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("NOT_VALID_JSON_AT_ALL"));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectErrorMatches(e -> e instanceof LlmClient.LlmCallException)
                .verify();
    }

    @Test
    void callFailsOnWrongStopReason() {
        String responseWithMaxTokens = "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"partial\"}],"
                + "\"stop_reason\":\"max_tokens\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(responseWithMaxTokens));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectErrorMatches(e -> e instanceof LlmClient.LlmCallException
                        && e.getMessage().contains("stop_reason"))
                .verify();
    }

    @Test
    void callFailsOnMissingTextContent() {
        String responseNoText = "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"thinking\",\"thinking\":\"some thinking\"}],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(responseNoText));

        StepVerifier.create(client.call("writer", "writer/v1", "sys", "usr", 1000, LlmClient.ThinkingConfig.disabled()))
                .expectErrorMatches(e -> e instanceof LlmClient.LlmCallException
                        && e.getMessage().contains("No text content"))
                .verify();
    }

    @Test
    void callFailsWithSanitizedErrorOnConnectionFailure() throws IOException {
        MockWebServer closedServer = new MockWebServer();
        closedServer.start();
        int port = closedServer.getPort();
        closedServer.shutdown();

        WebClient failingWebClient = WebClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
        LlmClient failingClient = new LlmClient(failingWebClient, "SECRET_KEY", MODEL, API_VERSION,
                Mockito.mock(LlmCallTelemetryService.class));

        StepVerifier.create(failingClient.call("writer", "writer/v1", "sys", "usr", 1000,
                        LlmClient.ThinkingConfig.disabled()))
                .consumeErrorWith(error -> {
                    assertThat(error).isInstanceOf(LlmClient.LlmCallException.class);
                    // Verify the exception chain does not contain the API key
                    Throwable current = error;
                    while (current != null) {
                        if (current.getMessage() != null) {
                            assertThat(current.getMessage()).doesNotContain("SECRET_KEY");
                        }
                        current = current.getCause();
                    }
                })
                .verify();
    }

    @Test
    void callAppliesPerCallTimeout() {
        // Use a short per-call timeout (200ms) so the test verifies the timeout wiring
        // without waiting the production 45s. The response is delayed 2s — well past the
        // 200ms budget — so the timeout fires first. A dedicated client is built with the
        // configurable per-call-timeout constructor; production wiring still uses 45s.
        java.time.Duration shortTimeout = java.time.Duration.ofMillis(200);
        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:" + server.getPort())
                .build();
        LlmClient fastTimeoutClient =
                new LlmClient(webClient, API_KEY, MODEL, API_VERSION, shortTimeout,
                        Mockito.mock(LlmCallTelemetryService.class));

        server.enqueue(new MockResponse()
                .setBodyDelay(2, java.util.concurrent.TimeUnit.SECONDS)
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("delayed")));

        StepVerifier.create(fastTimeoutClient.call("writer", "writer/v1", "sys", "usr", 1000,
                        LlmClient.ThinkingConfig.disabled()))
                .expectError()
                .verify(java.time.Duration.ofSeconds(5));
    }

    @Test
    void defaultPerCallTimeoutIsFortyFiveSeconds() {
        assertThat(LlmClient.DEFAULT_PER_CALL_TIMEOUT)
                .isEqualTo(java.time.Duration.ofSeconds(45));
    }

    @Test
    void callSanitizesTransportError() {
        // Test the sanitizeError static method directly
        org.springframework.web.reactive.function.client.WebClientRequestException requestException =
                new org.springframework.web.reactive.function.client.WebClientRequestException(
                        new RuntimeException("connection refused with key=SECRET"),
                        org.springframework.http.HttpMethod.POST,
                        java.net.URI.create("http://localhost:1234/v1/messages"),
                        org.springframework.http.HttpHeaders.EMPTY);

        Throwable sanitized = LlmClient.sanitizeError(requestException);

        assertThat(sanitized).isInstanceOf(LlmClient.LlmCallException.class);
        assertThat(sanitized.getMessage()).doesNotContain("SECRET");
        assertThat(sanitized.getMessage()).isEqualTo("LLM connection failed");
    }

    // ---- extractTextContent unit tests ----

    @Test
    void extractTextContentFindsLastTextBlock() {
        // Multiple content blocks: thinking + text — should return the text block
        String response = "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":["
                + "{\"type\":\"thinking\",\"thinking\":\"I am thinking...\"},"
                + "{\"type\":\"text\",\"text\":\"Final answer\"}"
                + "],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";

        String result = LlmClient.extractTextContent(response);
        assertThat(result).isEqualTo("Final answer");
    }

    @Test
    void extractTextContentConcatenatesMultipleTextBlocks() {
        // Several text blocks (interleaved with a thinking block) must be joined in order,
        // not reduced to the last one.
        String response = "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":["
                + "{\"type\":\"text\",\"text\":\"Część 1 \"},"
                + "{\"type\":\"thinking\",\"thinking\":\"...\"},"
                + "{\"type\":\"text\",\"text\":\"część 2\"}"
                + "],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";

        String result = LlmClient.extractTextContent(response);
        assertThat(result).isEqualTo("Część 1 część 2");
    }

    @Test
    void extractTextContentThrowsOnEmptyContent() {
        String response = "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"" + MODEL + "\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":25}}";

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> LlmClient.extractTextContent(response))
                .isInstanceOf(LlmClient.LlmCallException.class)
                .hasMessageContaining("No text content");
    }

    // ---- extractJson unit tests ----

    @Test
    void extractJsonStripsMarkdownCodeFence() {
        String input = "```json\n{\"key\":\"value\"}\n```";
        String result = LlmClient.extractJson(input);
        assertThat(result).isEqualTo("{\"key\":\"value\"}");
    }

    @Test
    void extractJsonStripsPlainCodeFence() {
        String input = "```\n{\"key\":\"value\"}\n```";
        String result = LlmClient.extractJson(input);
        assertThat(result).isEqualTo("{\"key\":\"value\"}");
    }

    @Test
    void extractJsonFindsObjectInText() {
        String input = "Here is the JSON: {\"status\":\"OK\"}";
        String result = LlmClient.extractJson(input);
        assertThat(result).isEqualTo("{\"status\":\"OK\"}");
    }

    @Test
    void extractJsonReturnsAsIsWhenNoWrapper() {
        String input = "{\"status\":\"OK\"}";
        String result = LlmClient.extractJson(input);
        assertThat(result).isEqualTo("{\"status\":\"OK\"}");
    }

    // ---- CriticRole.computeComposite unit test ----

    @Test
    void criticCompositeCalculationUsesCorrectWeights() {
        // All 10s: should produce 10.0
        CriticRole.CriticScores allTens = new CriticRole.CriticScores(10, 10, 10, 10, 10, 10);
        double composite = CriticRole.computeComposite(allTens);
        assertThat(composite).isEqualTo(10.0);
    }

    @Test
    void criticCompositeWithMixedScores() {
        // potencjal=8 (w=30), zaskoczenie=6 (w=20), spojnosc=7 (w=15),
        // oryginalnosc=5 (w=15), naturalnosc=9 (w=10), rytm=4 (w=10)
        // = (8*30 + 6*20 + 7*15 + 5*15 + 9*10 + 4*10) / 100
        // = (240 + 120 + 105 + 75 + 90 + 40) / 100
        // = 670 / 100 = 6.7
        CriticRole.CriticScores scores = new CriticRole.CriticScores(8, 6, 7, 5, 9, 4);
        double composite = CriticRole.computeComposite(scores);
        assertThat(composite).isEqualTo(6.7);
    }

    @Test
    void criticCompositeAllZeros() {
        CriticRole.CriticScores zeros = new CriticRole.CriticScores(0, 0, 0, 0, 0, 0);
        double composite = CriticRole.computeComposite(zeros);
        assertThat(composite).isEqualTo(0.0);
    }

    @Test
    void criticClampsScoresToZeroTenRange() {
        assertThat(CriticRole.clampScore(15)).isEqualTo(10);
        assertThat(CriticRole.clampScore(-3)).isEqualTo(0);
        assertThat(CriticRole.clampScore(7)).isEqualTo(7);
        assertThat(CriticRole.clampScore(0)).isEqualTo(0);
        assertThat(CriticRole.clampScore(10)).isEqualTo(10);
    }

    @Test
    void criticParseClampsOutOfRangeModelScores() {
        // Model returns scores above 10 and below 0; parsing must clamp before computing
        // the composite, so an out-of-range model answer cannot blow past the 0–10 scale.
        String response = "{\"reviews\":[{\"id\":\"w1\","
                + "\"scores\":{\"potencjal_komediowy\":99,\"zaskoczenie\":10,\"spojnosc\":10,"
                + "\"oryginalnosc\":10,\"naturalnosc\":10,\"rytm\":-5},"
                + "\"composite\":50.0,\"justification\":\"\",\"strongest\":\"\","
                + "\"weaknesses\":\"\",\"suggestions\":\"\",\"decision\":\"ACCEPT\"}]}";

        CriticRole.CriticResponse parsed = CriticRole.parseResponse(response);
        CriticRole.CriticReview review = parsed.reviews().get(0);
        assertThat(review.scores().potencjalKomediowy()).isEqualTo(10);
        assertThat(review.scores().rytm()).isEqualTo(0);
        // composite computed from clamped scores: all 10 except rytm=0 →
        // (10*30+10*20+10*15+10*15+10*10+0*10)/100 = 900/100 = 9.0
        assertThat(review.composite()).isEqualTo(9.0);
    }
}
