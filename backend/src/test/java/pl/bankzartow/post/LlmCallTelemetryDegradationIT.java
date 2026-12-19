package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.atLeastOnce;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * Degradation test for T-056: when LlmCallRepository.save() throws,
 * the SSE generation still completes with proposals (telemetry failure is silent).
 *
 * Uses the REAL Anthropic pipeline (MockWebServer), not the mock generator, so that
 * LlmClient.call() -> LlmCallTelemetryService.record() -> repository.save() is actually
 * exercised and the simulated failure is on the real code path (not dead code).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class LlmCallTelemetryDegradationIT {

    @LocalServerPort
    private int port;

    private static MockWebServer mockWebServer;

    @MockitoBean
    private LlmCallRepository llmCallRepository;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private LoginTokenService tokenService;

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

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "true");
        registry.add("app.post.anthropic.base-url",
                () -> "http://localhost:" + mockWebServer.getPort());
        registry.add("ANTHROPIC_API_KEY", () -> "test-degradation-key");
        // Keep the pipeline minimal (writer only) - this test is about telemetry
        // degradation, not full pipeline behaviour (already covered by LlmCallRoleIT).
        registry.add("app.post.pipeline.analyzer-enabled", () -> "false");
        registry.add("app.post.pipeline.critic-enabled", () -> "false");
        registry.add("app.post.pipeline.doctor-enabled", () -> "false");
        registry.add("app.post.alternate-endings.timeout", () -> "30s");
    }

    @BeforeEach
    void configureMockToFail() {
        doThrow(new RuntimeException("simulated telemetry DB failure"))
                .when(llmCallRepository).save(any());
    }

    @BeforeEach
    void clearData() {
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    private static String textResponse(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"" + escaped + "\"}],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"claude-opus-5-5\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}";
    }

    private static MockResponse ok(String body) {
        return new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(body);
    }

    @Test
    void telemetrySaveFailureDoesNotBlockSseProposals() throws Exception {
        mockWebServer.enqueue(ok(textResponse(
                "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta testowa\",\"technique\":\"irony\",\"selfScore\":8}"
                + "]}")));

        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart z bledem telemetrii", Instant.now()));

        String generationId = client.startGeneration(joke.getId());
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(15))) != null) {
                if ("proposal".equals(event.name())) {
                    events.add(event);
                }
            }
        }

        // SSE proposals are delivered even though every telemetry save() call throws.
        assertThat(events).hasSize(1);
        assertThat(events.stream().map(SseEvent::name)).containsOnly("proposal");

        // The failing save() path was actually exercised (not dead code) - this is
        // what proves the degradation is real, not a false-green test.
        verify(llmCallRepository, atLeastOnce()).save(any());
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }
}
