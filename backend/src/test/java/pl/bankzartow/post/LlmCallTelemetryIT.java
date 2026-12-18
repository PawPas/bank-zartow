package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.web.reactive.function.client.WebClient;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * IT for T-056: LlmClient records one llm_call row per call (success, HTTP error, timeout).
 * Uses MockWebServer for Anthropic and Testcontainers for the DB.
 * LlmClient is constructed directly (not through the SSE endpoint) to allow
 * short per-call timeouts without touching production wiring.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(TestcontainersConfiguration.class)
class LlmCallTelemetryIT {

    private static MockWebServer mockWebServer;

    @Autowired
    private LlmCallTelemetryService telemetryService;

    @Autowired
    private LlmCallRepository llmCallRepository;

    @BeforeAll
    static void startServer() throws IOException {
        mockWebServer = new MockWebServer();
        mockWebServer.start();
    }

    @AfterAll
    static void stopServer() throws IOException {
        if (mockWebServer != null) {
            mockWebServer.shutdown();
        }
    }

    @BeforeEach
    void clearData() {
        llmCallRepository.deleteAll();
    }

    private LlmClient buildClient(Duration timeout) {
        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:" + mockWebServer.getPort())
                .build();
        return new LlmClient(webClient, "test-key", "claude-haiku-5-5", "2023-06-01",
                timeout, telemetryService);
    }

    private static String anthropicResponse(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"" + escaped + "\"}],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"claude-haiku-5-5\","
                + "\"usage\":{\"input_tokens\":42,\"output_tokens\":17}}";
    }

    // ---- success ----

    @Test
    void successfulCallRecordsRowWithTokenCounts() {
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("Odpowiedz modelu")));

        buildClient(Duration.ofSeconds(10))
                .call("writer", "writer/v1", "system", "user", 1000,
                        LlmClient.ThinkingConfig.disabled())
                .block(Duration.ofSeconds(5));

        List<LlmCall> rows = llmCallRepository.findAll();
        assertThat(rows).hasSize(1);
        LlmCall row = rows.get(0);
        assertThat(row.getRole()).isEqualTo("writer");
        assertThat(row.getProvider()).isEqualTo("anthropic");
        assertThat(row.getModel()).isEqualTo("claude-haiku-5-5");
        assertThat(row.getPromptVersion()).isEqualTo("writer/v1");
        assertThat(row.getInputTokens()).isEqualTo(42);
        assertThat(row.getOutputTokens()).isEqualTo(17);
        assertThat(row.getStopReason()).isEqualTo("end_turn");
        assertThat(row.getErrorType()).isNull();
        assertThat(row.getDurationMs()).isGreaterThanOrEqualTo(0);
        assertThat(row.getCreatedAt()).isNotNull();
        // No joke content in any column
        assertThat(row.getRole()).doesNotContain("Odpowiedz");
        assertThat(row.getModel()).doesNotContain("Odpowiedz");
        assertThat(row.getPromptVersion()).doesNotContain("Odpowiedz");
    }

    // ---- HTTP 500 ----

    @Test
    void httpErrorRecordsRowWithErrorTypeAndNoTokens() {
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(500)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"error\":{\"type\":\"server_error\"}}"));

        try {
            buildClient(Duration.ofSeconds(10))
                    .call("critic", "critic/v1", "system", "user", 1000,
                            LlmClient.ThinkingConfig.disabled())
                    .block(Duration.ofSeconds(5));
        } catch (Exception ignored) {
            // expected error
        }

        List<LlmCall> rows = llmCallRepository.findAll();
        assertThat(rows).hasSize(1);
        LlmCall row = rows.get(0);
        assertThat(row.getRole()).isEqualTo("critic");
        assertThat(row.getErrorType()).isEqualTo("LlmHttpStatusError");
        assertThat(row.getInputTokens()).isNull();
        assertThat(row.getOutputTokens()).isNull();
        assertThat(row.getStopReason()).isNull();
        assertThat(row.getDurationMs()).isGreaterThanOrEqualTo(0);
    }

    // ---- timeout ----

    @Test
    void timeoutRecordsRowWithErrorTypeAndNoTokens() {
        mockWebServer.enqueue(new MockResponse()
                .setBodyDelay(2, TimeUnit.SECONDS)
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(anthropicResponse("slow")));

        try {
            buildClient(Duration.ofMillis(200))
                    .call("doctor", "doctor/v1", "system", "user", 1000,
                            LlmClient.ThinkingConfig.disabled())
                    .block(Duration.ofSeconds(5));
        } catch (Exception ignored) {
            // expected error
        }

        List<LlmCall> rows = llmCallRepository.findAll();
        assertThat(rows).hasSize(1);
        LlmCall row = rows.get(0);
        assertThat(row.getRole()).isEqualTo("doctor");
        assertThat(row.getErrorType()).isNotNull().isNotBlank();
        assertThat(row.getErrorType()).containsIgnoringCase("Timeout");
        assertThat(row.getInputTokens()).isNull();
        assertThat(row.getOutputTokens()).isNull();
        assertThat(row.getDurationMs()).isGreaterThanOrEqualTo(0);
    }
}
