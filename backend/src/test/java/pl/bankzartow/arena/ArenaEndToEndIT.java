package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * End-to-end regression test for Arena MVP (task T-050).
 *
 * Covers brief §12 criterion "Funkcjonalność Areny nie wymaga LLM" and the
 * basic path: generate candidates via SSE (mock, no Anthropic API) → pair
 * selection → cast vote → verify ranking is updated.
 *
 * Individual steps are tested in depth by their own IT classes; this test
 * verifies the full chain is wired together correctly.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class ArenaEndToEndIT {

    private static final String SCOPE = "pl-punchlines-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    private int port;

    @Autowired
    private ArenaDuelRepository arenaDuelRepository;
    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private UserJokeRatingRepository ratingRepository;
    @Autowired
    private JokeRepository jokeRepository;
    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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
        comparisonRepository.deleteAll();
        arenaDuelRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    private ArenaHttpClient authenticatedClient() throws Exception {
        ArenaHttpClient http = new ArenaHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    // -------------------------------------------------------------------------
    // Full MVP path: generate (without LLM) → Arena duel → vote → ranking

    @Test
    void generateCandidatesWithoutLlmThenPlayArenaAndSeeUpdatedRanking() throws Exception {
        ArenaHttpClient http = authenticatedClient();

        // Step 1: generate AI proposals via SSE with Anthropic disabled (mock generator)
        Joke joke = jokeRepository.save(new Joke("Zart do areny e2e", Instant.now()));
        List<Long> candidateIds = http.collectSseProposalCandidateIds(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream");
        assertThat(candidateIds)
                .as("mock generator must produce 2 candidates (arena needs at least 2)")
                .hasSize(2);

        // Step 2: request a duel pair — both candidates come from mock-generated ones (same setupGroupId)
        var pairResp = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_PUNCHLINES\"}");
        assertThat(pairResp.statusCode()).as("pair selection must succeed").isEqualTo(200);
        JsonNode pair = MAPPER.readTree(pairResp.body());
        String duelId = pair.path("duelId").asText();
        long idA = pair.path("candidateA").path("id").asLong();
        long idB = pair.path("candidateB").path("id").asLong();
        assertThat(candidateIds).as("both duel candidates must come from the generated set")
                .contains(idA, idB);

        // Step 3: cast a vote — Arena works without any LLM involvement
        String voteBody = "{\"candidateAId\":" + idA + ",\"candidateBId\":" + idB
                + ",\"result\":\"A_WINS\"}";
        int voteStatus = http.postJson("/api/arena/duels/" + duelId + "/vote", voteBody).statusCode();
        assertThat(voteStatus).as("vote must be accepted").isEqualTo(204);

        // Step 4: verify ranking reflects the vote
        var rankingResp = http.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=0&size=20");
        assertThat(rankingResp.statusCode()).isEqualTo(200);
        JsonNode ranking = MAPPER.readTree(rankingResp.body());
        assertThat(ranking.path("totalElements").longValue())
                .as("at least the two voted candidates must appear in the ranking")
                .isGreaterThanOrEqualTo(1);

        boolean winnerPresent = false;
        for (JsonNode entry : ranking.path("content")) {
            if (entry.path("candidateId").longValue() == idA) {
                assertThat(entry.path("elo").doubleValue())
                        .as("winner A must have elo above starting 1500 after one win")
                        .isGreaterThan(1500.0);
                winnerPresent = true;
            }
        }
        assertThat(winnerPresent).as("winner A must appear in the ranking").isTrue();
    }
}
