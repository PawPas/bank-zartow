package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * Integration tests for T-096: GET /api/jokes/{id}/alternate-endings/{generationId}/candidates.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationCandidatesIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private GenerationJobService generationJobService;

    @Autowired
    private GenerationCandidateRepository candidateRepository;

    @Autowired
    private GenerationCandidateService generationCandidateService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "2");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        jdbc.update("DELETE FROM generation_candidate");
        jokeRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    record Setup(long jokeId, String generationId) {}

    private Setup createJob(String owner) {
        Joke joke = jokeRepository.save(new Joke("Żart " + UUID.randomUUID(), Instant.now()));
        String genId = UUID.randomUUID().toString();
        generationJobService.startOrFindRunning(genId, joke.getId(), owner,
                "hash-" + UUID.randomUUID(), Instant.now(), null);
        return new Setup(joke.getId(), genId);
    }

    private void insertCandidate(String genId, String punchline, String technique,
                                  String rejectionStage, String rejectionReason) {
        jdbc.update("""
                INSERT INTO generation_candidate
                    (generation_id, punchline, technique, provider, model, prompt_version,
                     rejection_stage, rejection_reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                genId, punchline, technique, "mock-provider", "mock-model", "v1",
                rejectionStage, rejectionReason, Timestamp.from(Instant.now()));
    }

    private String candidatesUrl(long jokeId, String generationId) {
        return "/api/jokes/" + jokeId + "/alternate-endings/" + generationId + "/candidates";
    }

    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    @Test
    void wideGeneration_returnsAllCandidatesWithCorrectStatus() throws Exception {
        Setup s = createJob(AuthTestFixtures.EMAIL);
        insertCandidate(s.generationId(), "Zaakceptowana puenta", "ABSURD", null, null);
        insertCandidate(s.generationId(), "Za długa puenta", "GRA_SLOW",
                "deterministic_filter", "TOO_LONG");
        insertCandidate(s.generationId(), "Duplikat", "ANTYKLIMAKS",
                "deterministic_filter", "DUPLICATE");

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get(candidatesUrl(s.jokeId(), s.generationId()));

        assertThat(resp.statusCode()).isEqualTo(200);
        List<Object> list = JsonPath.read(resp.body(), "$");
        assertThat(list).hasSize(3);

        assertThat((String) JsonPath.read(resp.body(), "$[0].status")).isEqualTo("ACCEPTED");
        assertThat((String) JsonPath.read(resp.body(), "$[0].text")).isEqualTo("Zaakceptowana puenta");
        assertThat((String) JsonPath.read(resp.body(), "$[0].mechanism")).isEqualTo("ABSURD");
        assertThat(JsonPath.<Object>read(resp.body(), "$[0].rejectionStage")).isNull();
        assertThat(JsonPath.<Object>read(resp.body(), "$[0].rejectionReason")).isNull();

        assertThat((String) JsonPath.read(resp.body(), "$[1].status")).isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(resp.body(), "$[1].mechanism")).isEqualTo("GRA_SLOW");
        assertThat((String) JsonPath.read(resp.body(), "$[1].rejectionStage")).isEqualTo("deterministic_filter");
        assertThat((String) JsonPath.read(resp.body(), "$[1].rejectionReason")).isEqualTo("TOO_LONG");

        assertThat((String) JsonPath.read(resp.body(), "$[2].status")).isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(resp.body(), "$[2].rejectionReason")).isEqualTo("DUPLICATE");

        // provider and model must not be exposed
        assertThat(resp.body()).doesNotContain("mock-model");
        assertThat(resp.body()).doesNotContain("mock-provider");
    }

    @Test
    void classicGeneration_returnsEmptyList() throws Exception {
        Setup s = createJob(AuthTestFixtures.EMAIL);
        // No rows in generation_candidate — simulates classic mode

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get(candidatesUrl(s.jokeId(), s.generationId()));

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(resp.body(), "$")).isEmpty();
    }

    @Test
    void wrongJokeId_returns404() throws Exception {
        Setup s = createJob(AuthTestFixtures.EMAIL);
        Joke otherJoke = jokeRepository.save(new Joke("Inny żart", Instant.now()));

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get(candidatesUrl(otherJoke.getId(), s.generationId()));

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void wrongOwner_returns404() throws Exception {
        Setup s = createJob("other-user@example.test");

        SseTestClient client = authenticatedClient(); // logs in as AuthTestFixtures.EMAIL
        HttpResponse<String> resp = client.get(candidatesUrl(s.jokeId(), s.generationId()));

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void candidatesAreOrderedByIdAsc_afterMarkRejectedInReverseIdOrder() throws Exception {
        Setup s = createJob(AuthTestFixtures.EMAIL);

        // Save 3 candidates; DB sequence guarantees ascending IDs in insertion order.
        GenerationCandidate first  = generationCandidateService.save(s.generationId(), "Puenta A", "ABSURD",      "mock", "m", "v1");
        GenerationCandidate second = generationCandidateService.save(s.generationId(), "Puenta B", "GRA_SLOW",    "mock", "m", "v1");
        GenerationCandidate third  = generationCandidateService.save(s.generationId(), "Puenta C", "ANTYKLIMAKS", "mock", "m", "v1");

        // markRejected in reverse ID order: highest first, lowest last.
        generationCandidateService.markRejected(third.getId(),  "deterministic_filter", "TOO_LONG");
        generationCandidateService.markRejected(first.getId(),  "deterministic_filter", "DUPLICATE");

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get(candidatesUrl(s.jokeId(), s.generationId()));

        assertThat(resp.statusCode()).isEqualTo(200);
        List<Object> list = JsonPath.read(resp.body(), "$");
        assertThat(list).hasSize(3);

        // Regardless of markRejected call order, result must be sorted by ID ascending.
        assertThat((String) JsonPath.read(resp.body(), "$[0].text")).isEqualTo("Puenta A");
        assertThat((String) JsonPath.read(resp.body(), "$[1].text")).isEqualTo("Puenta B");
        assertThat((String) JsonPath.read(resp.body(), "$[2].text")).isEqualTo("Puenta C");

        assertThat((String) JsonPath.read(resp.body(), "$[0].status")).isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(resp.body(), "$[1].status")).isEqualTo("ACCEPTED");
        assertThat((String) JsonPath.read(resp.body(), "$[2].status")).isEqualTo("REJECTED");
    }

    @Test
    void unknownGenerationId_returns404() throws Exception {
        Setup s = createJob(AuthTestFixtures.EMAIL);

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get(candidatesUrl(s.jokeId(), UUID.randomUUID().toString()));

        assertThat(resp.statusCode()).isEqualTo(404);
    }
}
