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
 * Integration tests for T-121:
 * GET  /api/jokes/{id}/candidates/latest
 * POST /api/jokes/{id}/candidates/{cid}/dismiss
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class LatestCandidatesIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private GenerationJobService generationJobService;

    @Autowired
    private GenerationCandidateRepository candidateRepository;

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
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        jdbc.update("DELETE FROM generation_candidate");
        jdbc.update("DELETE FROM generation_job");
        jokeRepository.deleteAll();
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private long createJoke(String content) {
        return jokeRepository.save(new Joke(content, Instant.now())).getId();
    }

    private String createCompletedJob(long jokeId, String owner, Instant startedAt) {
        String genId = UUID.randomUUID().toString();
        generationJobService.startOrFindRunning(genId, jokeId, owner, "hash-" + genId, startedAt, null);
        generationJobService.markCompleted(genId, startedAt.plusSeconds(5));
        return genId;
    }

    private long insertCandidate(String genId, String punchline) {
        jdbc.update("""
                INSERT INTO generation_candidate
                    (generation_id, punchline, technique, provider, model, prompt_version, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                genId, punchline, "ABSURD", "mock", "mock-model", "v1",
                Timestamp.from(Instant.now()));
        return jdbc.queryForObject(
                "SELECT id FROM generation_candidate WHERE generation_id = ? AND punchline = ?",
                Long.class, genId, punchline);
    }

    // ─── GET /candidates/latest ───────────────────────────────────────────────

    @Test
    void latestCandidates_returnsEmptyListWhenNoGenerationExists() throws Exception {
        long jokeId = createJoke("Żart bez generacji");
        SseTestClient client = authenticatedClient();

        HttpResponse<String> resp = client.get("/api/jokes/" + jokeId + "/candidates/latest");

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(resp.body(), "$")).isEmpty();
    }

    @Test
    void latestCandidates_returnsCandidatesFromMostRecentCompletedGeneration() throws Exception {
        long jokeId = createJoke("Żart z dwiema generacjami");
        String oldGenId = createCompletedJob(jokeId, AuthTestFixtures.EMAIL, Instant.now().minusSeconds(60));
        String newGenId = createCompletedJob(jokeId, AuthTestFixtures.EMAIL, Instant.now());
        insertCandidate(oldGenId, "Stara puenta");
        insertCandidate(newGenId, "Nowa puenta A");
        insertCandidate(newGenId, "Nowa puenta B");

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get("/api/jokes/" + jokeId + "/candidates/latest");

        assertThat(resp.statusCode()).isEqualTo(200);
        List<String> texts = JsonPath.read(resp.body(), "$[*].text");
        assertThat(texts).containsExactlyInAnyOrder("Nowa puenta A", "Nowa puenta B");
        assertThat(texts).doesNotContain("Stara puenta");
    }

    @Test
    void latestCandidates_excludesDismissedCandidates() throws Exception {
        long jokeId = createJoke("Żart z odrzuconymi");
        String genId = createCompletedJob(jokeId, AuthTestFixtures.EMAIL, Instant.now());
        long candidateId = insertCandidate(genId, "Widoczna puenta");
        long dismissedId = insertCandidate(genId, "Odrzucona puenta");

        jdbc.update("UPDATE generation_candidate SET dismissed_at = ? WHERE id = ?",
                Timestamp.from(Instant.now()), dismissedId);

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.get("/api/jokes/" + jokeId + "/candidates/latest");

        assertThat(resp.statusCode()).isEqualTo(200);
        List<String> texts = JsonPath.read(resp.body(), "$[*].text");
        assertThat(texts).containsExactly("Widoczna puenta");
        assertThat(texts).doesNotContain("Odrzucona puenta");
        // ensure dismissed row still exists in DB
        assertThat(candidateRepository.findById(dismissedId)).isPresent();
    }

    // ─── POST /candidates/{cid}/dismiss ──────────────────────────────────────

    @Test
    void dismiss_setsDismissedAtAndCandidateDisappearsFromLatest() throws Exception {
        long jokeId = createJoke("Żart do dismiss");
        String genId = createCompletedJob(jokeId, AuthTestFixtures.EMAIL, Instant.now());
        long candidateId = insertCandidate(genId, "Puenta do odrzucenia");
        long countBefore = candidateRepository.count();

        SseTestClient client = authenticatedClient();
        HttpResponse<String> dismissResp = client.post(
                "/api/jokes/" + jokeId + "/candidates/" + candidateId + "/dismiss", "");

        assertThat(dismissResp.statusCode()).isEqualTo(200);

        // row still exists (soft delete)
        assertThat(candidateRepository.count())
                .as("dismiss must not hard-delete the row")
                .isEqualTo(countBefore);
        GenerationCandidate candidate = candidateRepository.findById(candidateId).orElseThrow();
        assertThat(candidate.getDismissedAt())
                .as("dismissed_at must be set after dismiss")
                .isNotNull();

        // candidate no longer appears in /candidates/latest
        HttpResponse<String> latestResp = client.get("/api/jokes/" + jokeId + "/candidates/latest");
        List<Object> remaining = JsonPath.read(latestResp.body(), "$");
        assertThat(remaining).as("dismissed candidate must not appear in /candidates/latest").isEmpty();
    }

    @Test
    void dismiss_isIdempotent() throws Exception {
        long jokeId = createJoke("Żart idempotent dismiss");
        String genId = createCompletedJob(jokeId, AuthTestFixtures.EMAIL, Instant.now());
        long candidateId = insertCandidate(genId, "Puenta do dwukrotnego odrzucenia");

        SseTestClient client = authenticatedClient();
        client.post("/api/jokes/" + jokeId + "/candidates/" + candidateId + "/dismiss", "");
        // second call must not error
        HttpResponse<String> resp = client.post(
                "/api/jokes/" + jokeId + "/candidates/" + candidateId + "/dismiss", "");

        assertThat(resp.statusCode()).isEqualTo(200);
    }

    @Test
    void dismiss_returns404ForCandidateFromAnotherJoke() throws Exception {
        long joke1 = createJoke("Żart 1");
        long joke2 = createJoke("Żart 2");
        String genId = createCompletedJob(joke2, AuthTestFixtures.EMAIL, Instant.now());
        long candidateId = insertCandidate(genId, "Puenta żartu 2");

        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = client.post(
                "/api/jokes/" + joke1 + "/candidates/" + candidateId + "/dismiss", "");

        assertThat(resp.statusCode()).isEqualTo(404);
    }
}
