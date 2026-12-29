package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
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
 * Integration tests for T-114 Part 2: generation-candidate rating endpoint.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationCandidateRatingIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private GenerationCandidateService candidateService;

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
        jdbc.update("DELETE FROM generation_candidate_rating");
        jdbc.update("DELETE FROM generation_candidate");
        jdbc.update("DELETE FROM generation_job");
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

    private ScenarioData setup(String owner) {
        Joke joke = jokeRepository.save(new Joke("Żart " + UUID.randomUUID(), Instant.now()));
        String genId = UUID.randomUUID().toString();
        generationJobService.startOrFindRunning(genId, joke.getId(), owner,
                "hash" + UUID.randomUUID(), Instant.now(), null);
        GenerationCandidate candidate = candidateService.save(
                genId, "Puenta testowa", "ABSURD", "mock", "m", "v1");
        return new ScenarioData(joke.getId(), candidate.getId(), genId);
    }

    record ScenarioData(long jokeId, long candidateId, String generationId) {}

    private HttpResponse<String> postRating(SseTestClient client, long jokeId,
                                             long candidateId, int score) throws Exception {
        return client.post(
                "/api/jokes/" + jokeId + "/generation-candidates/" + candidateId + "/rating",
                "{\"score\":" + score + "}");
    }

    private HttpResponse<String> getCandidates(SseTestClient client, long jokeId,
                                                String generationId) throws Exception {
        return client.get(
                "/api/jokes/" + jokeId + "/alternate-endings/" + generationId + "/candidates");
    }

    // -------------------------------------------------------------------------
    // Valid ratings
    // -------------------------------------------------------------------------

    @Test
    void score3_returns200WithCandidateIdAndScore() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(), 3);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((int) JsonPath.read(resp.body(), "$.candidateId")).isEqualTo((int) d.candidateId());
        assertThat((int) JsonPath.read(resp.body(), "$.userScore")).isEqualTo(3);
    }

    @Test
    void secondRating_overwritesFirst() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        postRating(client, d.jokeId(), d.candidateId(), 2);
        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(), 5);

        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat((int) JsonPath.read(resp.body(), "$.userScore")).isEqualTo(5);

        // Verify DB has only one row with score=5
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM generation_candidate_rating WHERE candidate_id = ?",
                Integer.class, d.candidateId());
        assertThat(count).isEqualTo(1);
        Integer dbScore = jdbc.queryForObject(
                "SELECT user_score FROM generation_candidate_rating WHERE candidate_id = ?",
                Integer.class, d.candidateId());
        assertThat(dbScore).isEqualTo(5);
    }

    // -------------------------------------------------------------------------
    // userScore visible in GET /candidates
    // -------------------------------------------------------------------------

    @Test
    void userScore_visibleInGetCandidates() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        postRating(client, d.jokeId(), d.candidateId(), 4);

        HttpResponse<String> candidatesResp = getCandidates(client, d.jokeId(), d.generationId());
        assertThat(candidatesResp.statusCode()).isEqualTo(200);

        List<Integer> userScores = JsonPath.read(candidatesResp.body(), "$[*].userScore");
        assertThat(userScores).containsExactly(4);
    }

    @Test
    void noRating_userScoreIsNullInGetCandidates() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        HttpResponse<String> candidatesResp = getCandidates(client, d.jokeId(), d.generationId());
        assertThat(candidatesResp.statusCode()).isEqualTo(200);

        // userScore is null when no rating has been submitted
        Object userScore = JsonPath.read(candidatesResp.body(), "$[0].userScore");
        assertThat(userScore).isNull();
    }

    // -------------------------------------------------------------------------
    // 404 cases
    // -------------------------------------------------------------------------

    @Test
    void nonExistentCandidate_returns404() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        HttpResponse<String> resp = postRating(client, d.jokeId(), 99999999L, 3);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    @Test
    void candidateOfDifferentJoke_returns404() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d1 = setup(AuthTestFixtures.EMAIL);
        ScenarioData d2 = setup(AuthTestFixtures.EMAIL);

        // candidateId from d2 with jokeId from d1 → 404
        HttpResponse<String> resp = postRating(client, d1.jokeId(), d2.candidateId(), 3);

        assertThat(resp.statusCode()).isEqualTo(404);
    }

    // -------------------------------------------------------------------------
    // 422 cases
    // -------------------------------------------------------------------------

    @Test
    void score0_returns422() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(), 0);

        assertThat(resp.statusCode()).isEqualTo(422);
    }

    @Test
    void score6_returns422() throws Exception {
        SseTestClient client = authenticatedClient();
        ScenarioData d = setup(AuthTestFixtures.EMAIL);

        HttpResponse<String> resp = postRating(client, d.jokeId(), d.candidateId(), 6);

        assertThat(resp.statusCode()).isEqualTo(422);
    }
}
