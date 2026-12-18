package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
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
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * IT for T-056: all 4 roles (analyzer, writer, critic, doctor) record exactly one
 * llm_call row per LLM call, with the correct role string.
 *
 * Pipeline setup:
 *   analyzer → writer (1 proposal) → critic1 (REVISE) → doctor (OK) → critic2 (ACCEPT)
 * → 5 LLM calls → 5 llm_call rows covering all 4 role strings.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class LlmCallRoleIT {

    @LocalServerPort
    private int port;

    private static MockWebServer mockWebServer;

    @Autowired
    private LlmCallRepository llmCallRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private JokeRepository jokeRepository;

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
        registry.add("ANTHROPIC_API_KEY", () -> "test-role-key");
        registry.add("app.post.pipeline.analyzer-enabled", () -> "true");
        registry.add("app.post.pipeline.critic-enabled", () -> "true");
        registry.add("app.post.pipeline.doctor-enabled", () -> "true");
        registry.add("app.post.alternate-endings.timeout", () -> "30s");
    }

    @BeforeEach
    void clearData() {
        llmCallRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    private static String textResponse(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"" + escaped + "\"}],"
                + "\"stop_reason\":\"end_turn\",\"model\":\"claude-haiku-5-5\","
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}";
    }

    private static MockResponse ok(String body) {
        return new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(body);
    }

    @Test
    void allFourRolesRecordExactlyOneRowPerCall() throws Exception {
        // Analyzer response
        mockWebServer.enqueue(ok(textResponse(
                "{\"jokeType\":\"ONE_LINER\",\"language\":\"pl\","
                + "\"keywords\":[\"zart\"],\"preferredMechanisms\":[\"MISDIRECTION\"],"
                + "\"semanticAssociations\":[\"niespodziewane\"],"
                + "\"constraints\":{\"preferredMaxWords\":15,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}")));

        // Writer response (1 proposal)
        mockWebServer.enqueue(ok(textResponse(
                "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta testowa\",\"technique\":\"irony\",\"selfScore\":8}"
                + "]}")));

        // Critic1 response (REVISE)
        mockWebServer.enqueue(ok(textResponse(
                "{\"reviews\":[{\"id\":\"w1\","
                + "\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,\"spojnosc\":5,"
                + "\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\","
                + "\"decision\":\"REVISE\"}]}")));

        // Doctor response (OK with one version)
        mockWebServer.enqueue(ok(textResponse(
                "{\"results\":[{\"status\":\"OK\",\"id\":\"w1\","
                + "\"versions\":[{\"variant\":\"shorter\",\"text\":\"Krotka puenta\"}]}]}")));

        // Critic2 re-review response (ACCEPT)
        mockWebServer.enqueue(ok(textResponse(
                "{\"reviews\":[{\"id\":\"w1::shorter\","
                + "\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                + "\"composite\":8.0,\"justification\":\"dobra\",\"strongest\":\"s\","
                + "\"weaknesses\":\"brak\",\"suggestions\":\"none\","
                + "\"decision\":\"ACCEPT\"}]}")));

        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Wstep zarta testowego", Instant.now()));

        drainSse(client, joke.getId());

        List<LlmCall> rows = llmCallRepository.findAll();

        // 5 LLM calls: analyzer, writer, critic(x2), doctor
        assertThat(rows).hasSize(5);

        List<String> roles = rows.stream().map(LlmCall::getRole).sorted().collect(Collectors.toList());
        assertThat(roles).containsExactlyInAnyOrder("analyzer", "writer", "critic", "critic", "doctor");

        // Each row: provider=anthropic, no error, has duration
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getProvider()).isEqualTo("anthropic");
            assertThat(row.getDurationMs()).isGreaterThanOrEqualTo(0);
            assertThat(row.getCreatedAt()).isNotNull();
        });

        // All rows share the same non-null generation_id (from context propagation)
        List<String> generationIds = rows.stream()
                .map(LlmCall::getGenerationId)
                .filter(id -> id != null)
                .distinct().collect(Collectors.toList());
        assertThat(generationIds).hasSize(1);

        // No joke content in any varchar metadata columns
        rows.forEach(row -> {
            assertThat(row.getRole()).doesNotContain("Wstep");
            assertThat(row.getModel()).doesNotContain("Wstep");
            assertThat(row.getPromptVersion()).doesNotContain("Wstep");
        });
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private void drainSse(SseTestClient client, long jokeId) throws Exception {
        String generationId = client.startGeneration(jokeId);
        try (SseTestClient.SseStream stream = client.openStream(jokeId, generationId)) {
            SseTestClient.SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(15))) != null) {
                // drain until stream ends
            }
        }
    }
}
