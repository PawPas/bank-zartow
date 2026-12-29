package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.jdbc.core.JdbcTemplate;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * Integration tests for T-094: candidate rating API (POST /rating, GET /rating-report).
 *
 * <p>All test data is created via service calls, bypassing SSE. The mock generator
 * is configured but not used by most tests.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class CandidateRatingIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private GenerationResultRepository resultRepository;

    @Autowired
    private JokeCandidateRatingRepository ratingRepository;

    @Autowired
    private CandidateWriteService candidateWriteService;

    @Autowired
    private GenerationResultService generationResultService;

    @Autowired
    private GenerationJobService generationJobService;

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
        ratingRepository.deleteAll();
        resultRepository.deleteAll();
        candidateRepository.deleteAll();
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

    /**
     * Creates a Joke + GenerationJob + JokeCandidate + GenerationResult chain
     * and returns the generation_result ID (as UUID).
     */
    private ScenarioData setup(String owner, Double aiScore) {
        return setup(owner, aiScore, "Tekst puenty setup", "Intro setup");
    }

    private ScenarioData setup(String owner, Double aiScore, String punchline, String intro) {
        Joke joke = jokeRepository.save(new Joke("Żart " + UUID.randomUUID(), Instant.now()));
        String genId = UUID.randomUUID().toString();
        generationJobService.startOrFindRunning(genId, joke.getId(), owner,
                "hash" + UUID.randomUUID(), Instant.now(), null);
        JokeCandidate candidate = candidateWriteService.saveOrFind(
                owner, joke.getId(), intro, punchline, genId, "mock", "v1");
        GenerationResult result = generationResultService.save(
                genId, 0, candidate.getId(), owner, "classic", null, null, aiScore, null, null);
        return new ScenarioData(joke.getId(), candidate.getId(), result.getId(), aiScore);
    }

    private HttpResponse<String> postRating(SseTestClient client, long jokeId, long candidateId,
                                             String resultId, int score) throws Exception {
        return client.post(
                "/api/jokes/" + jokeId + "/candidates/" + candidateId + "/rating",
                "{\"score\":" + score + ",\"resultId\":\"" + resultId + "\"}");
    }

    private HttpResponse<String> getRatingReport(SseTestClient client) throws Exception {
        return client.get("/api/jokes/candidates/rating-report");
    }

    record ScenarioData(long jokeId, long candidateId, UUID resultId, Double aiScore) {}

    private void archiveCandidate(long candidateId) {
        jdbc.update("""
                UPDATE joke_candidate
                SET status = 'ARCHIVED', setup = '[archived]', punchline = '[archived]',
                    content_hash = NULL, setup_group_id = '[archived]'
                WHERE id = ?
                """, candidateId);
    }

    // -------------------------------------------------------------------------
    // Valid scores
    // -------------------------------------------------------------------------

    @Test
    void score1_returns200WithCandidateIdAndAiScore() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 7.5);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 1);

        assertThat(resp.statusCode()).isEqualTo(200);
        String body = resp.body();
        assertThat((Number) JsonPath.read(body, "$.userScore")).isEqualTo(1);
        assertThat(((Number) JsonPath.read(body, "$.aiScore")).doubleValue()).isEqualTo(7.5);
        assertThat(JsonPath.read(body, "$.candidateId").toString())
                .isEqualTo(String.valueOf(d.candidateId()));
    }

    @Test
    void score5_returns200() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 9.0);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 5);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((Number) JsonPath.read(resp.body(), "$.userScore")).isEqualTo(5);
    }

    @Test
    void nullAiScore_reveals_null() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, null);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(200);
        // aiScore should be null in response
        assertThat(resp.body()).contains("\"aiScore\":null");
    }

    // -------------------------------------------------------------------------
    // Invalid scores
    // -------------------------------------------------------------------------

    @Test
    void score0_returns422() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 0);

        assertThat(resp.statusCode()).isEqualTo(422);
    }

    @Test
    void score6_returns422() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 6);

        assertThat(resp.statusCode()).isEqualTo(422);
    }

    // -------------------------------------------------------------------------
    // Upsert (idempotency and correction)
    // -------------------------------------------------------------------------

    @Test
    void repeatPostSameRequest_onlyOneRatingRow() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 6.0);

        postRating(client, d.jokeId(), d.candidateId(), d.resultId().toString(), 3);
        postRating(client, d.jokeId(), d.candidateId(), d.resultId().toString(), 3);

        assertThat(ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(
                AuthTestFixtures.EMAIL)).hasSize(1);
    }

    @Test
    void correction_updatesCurrentButPreservesFirst() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d1 = setup(AuthTestFixtures.EMAIL, 8.5, "Puenta pierwsza", "Intro");
        ScenarioData d2 = setup(AuthTestFixtures.EMAIL, 6.0, "Puenta pierwsza", "Intro");

        // First rating: score 4 for d1
        HttpResponse<String> first = postRating(client, d1.jokeId(), d1.candidateId(),
                d1.resultId().toString(), 4);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(first.body(), "$.aiScore")).doubleValue()).isEqualTo(8.5);

        // Correction: score 2 for the same candidate but different generation_result (d2)
        HttpResponse<String> correction = postRating(client, d2.jokeId(), d1.candidateId(),
                d2.resultId().toString(), 2);
        assertThat(correction.statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(correction.body(), "$.aiScore")).doubleValue()).isEqualTo(6.0);

        // Report should have first=(4, 8.5), current=(2, 6.0)
        HttpResponse<String> report = getRatingReport(client);
        assertThat(report.statusCode()).isEqualTo(200);
        String reportBody = report.body();
        List<Object> reportList = JsonPath.read(reportBody, "$");
        assertThat(reportList).hasSize(1);

        // Current rating
        assertThat((Number) JsonPath.read(reportBody, "$[0].userScore")).isEqualTo(2);
        assertThat(((Number) JsonPath.read(reportBody, "$[0].aiScore")).doubleValue()).isEqualTo(6.0);

        // First rating preserved
        assertThat((Number) JsonPath.read(reportBody, "$[0].first.userScore")).isEqualTo(4);
        assertThat(((Number) JsonPath.read(reportBody, "$[0].first.aiScore")).doubleValue()).isEqualTo(8.5);
    }

    // -------------------------------------------------------------------------
    // Authorization and isolation
    // -------------------------------------------------------------------------

    @Test
    void wrongOwner_returns404() throws Exception {
        // generation_result created for a different owner
        ScenarioData d = setup("other-user@example.test", 5.0);
        SseTestClient client = authenticatedClient();

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
        assertThat(ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(
                AuthTestFixtures.EMAIL)).isEmpty();
    }

    @Test
    void wrongJokeId_returns404() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);
        Joke otherJoke = jokeRepository.save(new Joke("Inny żart", Instant.now()));
        SseTestClient client = authenticatedClient();

        // Try to rate using a different jokeId (doesn't match the generation_job)
        HttpResponse<String> resp = postRating(client, otherJoke.getId(), d.candidateId(),
                d.resultId().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
        assertThat(ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(
                AuthTestFixtures.EMAIL)).isEmpty();
    }

    @Test
    void wrongCandidateId_returns404() throws Exception {
        ScenarioData d1 = setup(AuthTestFixtures.EMAIL, 5.0, "Puenta A", "Intro");
        ScenarioData d2 = setup(AuthTestFixtures.EMAIL, 7.0, "Puenta B", "Intro");
        SseTestClient client = authenticatedClient();

        // Use d1's resultId but d2's candidateId — mismatch
        HttpResponse<String> resp = postRating(client, d1.jokeId(), d2.candidateId(),
                d1.resultId().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void invalidResultId_returns404() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);
        SseTestClient client = authenticatedClient();

        // Non-UUID string
        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                "not-a-uuid", 3);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownResultId_returns404() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);
        SseTestClient client = authenticatedClient();

        // Valid UUID but no matching row
        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                UUID.randomUUID().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    // -------------------------------------------------------------------------
    // Parallel POST
    // -------------------------------------------------------------------------

    @Test
    void parallelPost_producesExactlyOneRatingRow() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);
        SseTestClient client = authenticatedClient();

        // 10 concurrent POSTs with the same (candidateId, resultId, score)
        int threads = 10;
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            int score = (i % 5) + 1;
            futures.add(pool.submit(() -> {
                startGate.await();
                return postRating(client, d.jokeId(), d.candidateId(),
                        d.resultId().toString(), score).statusCode();
            }));
        }
        startGate.countDown();
        pool.shutdown();

        for (Future<Integer> f : futures) {
            assertThat(f.get()).isEqualTo(200);
        }

        // Despite concurrent submissions, exactly one rating row
        assertThat(ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(
                AuthTestFixtures.EMAIL)).hasSize(1);
    }

    // -------------------------------------------------------------------------
    // Retention scenarios
    // -------------------------------------------------------------------------

    @Test
    void archivedCandidate_newRatingReturns404() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 5.0);
        SseTestClient client = authenticatedClient();

        // Anonymize (archive) the candidate — direct SQL to avoid @Modifying transaction requirement
        archiveCandidate(d.candidateId());

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
        assertThat(ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(
                AuthTestFixtures.EMAIL)).isEmpty();
    }

    @Test
    void reportAfterRetention_preservesRatingNumbers() throws Exception {
        ScenarioData d = setup(AuthTestFixtures.EMAIL, 8.5);
        SseTestClient client = authenticatedClient();

        // Rate before retention
        HttpResponse<String> rateResp = postRating(client, d.jokeId(), d.candidateId(),
                d.resultId().toString(), 4);
        assertThat(rateResp.statusCode()).isEqualTo(200);

        // Anonymize candidate (simulate retention) — direct SQL to avoid @Modifying transaction requirement
        archiveCandidate(d.candidateId());

        // Report must still work and contain the rating scores
        HttpResponse<String> report = getRatingReport(client);
        assertThat(report.statusCode()).isEqualTo(200);
        String body = report.body();
        List<Object> list = JsonPath.read(body, "$");
        assertThat(list).hasSize(1);
        assertThat((Number) JsonPath.read(body, "$[0].userScore")).isEqualTo(4);
        assertThat(((Number) JsonPath.read(body, "$[0].aiScore")).doubleValue()).isEqualTo(8.5);
    }

    // -------------------------------------------------------------------------
    // Report correctness
    // -------------------------------------------------------------------------

    @Test
    void emptyReport_returnsEmptyList() throws Exception {
        SseTestClient client = authenticatedClient();
        HttpResponse<String> resp = getRatingReport(client);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(resp.body(), "$")).isEmpty();
    }
}
