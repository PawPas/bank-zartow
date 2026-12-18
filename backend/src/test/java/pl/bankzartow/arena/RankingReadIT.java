package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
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

/**
 * Integration tests for GET /api/arena/rankings/me (task T-045).
 * Covers sorting, provisional flag, pagination stability, and owner isolation.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class RankingReadIT {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final String OWNER = AuthTestFixtures.EMAIL;
    private static final String OTHER_OWNER = "other@example.test";
    private static final String SCOPE = RankingScopes.DEFAULT_PRIVATE_JOKES_SCOPE;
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
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        ratingRepository.deleteAll();
        comparisonRepository.deleteAll();
        arenaDuelRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    private ArenaHttpClient authenticatedClient() throws Exception {
        ArenaHttpClient http = new ArenaHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    private long createCandidate(String owner, String setup, String punchline) {
        return createCandidate(owner, setup, punchline, "group-test");
    }

    private long createCandidate(String owner, String setup, String punchline, String setupGroupId) {
        JokeCandidate c = new JokeCandidate(
                owner, null, setupGroupId,
                setup, punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private void createRating(String owner, long candidateId, double elo, int comparisonCount) {
        UserJokeRating rating = new UserJokeRating(
                owner, SCOPE, candidateId,
                BigDecimal.valueOf(elo), NOW, "elo-v1");
        rating.setComparisonCount(comparisonCount);
        ratingRepository.saveAndFlush(rating);
    }

    // -------------------------------------------------------------------------
    // sorting descending by elo, provisional flag for comparisonCount < 5

    @Test
    void returnsCandidatesSortedByEloDescWithCorrectProvisionalFlag() throws Exception {
        long id1 = createCandidate(OWNER, "Setup A", "Punchline A");
        long id2 = createCandidate(OWNER, "Setup B", "Punchline B");
        long id3 = createCandidate(OWNER, "Setup C", "Punchline C");
        long id4 = createCandidate(OWNER, "Setup D", "Punchline D");
        long id5 = createCandidate(OWNER, "Setup E", "Punchline E");

        createRating(OWNER, id1, 1600.0, 10); // provisional=false (10 >= 5)
        createRating(OWNER, id2, 1550.0, 5);  // provisional=false (5 >= 5)
        createRating(OWNER, id3, 1500.0, 4);  // provisional=true  (4 < 5)
        createRating(OWNER, id4, 1450.0, 1);  // provisional=true
        createRating(OWNER, id5, 1400.0, 0);  // provisional=true

        ArenaHttpClient http = authenticatedClient();
        var response = http.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=0&size=20");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = MAPPER.readTree(response.body());
        JsonNode content = json.get("content");
        assertThat(content).hasSize(5);
        assertThat(json.get("totalElements").longValue()).isEqualTo(5);

        assertThat(content.get(0).get("elo").doubleValue()).isEqualTo(1600.0);
        assertThat(content.get(1).get("elo").doubleValue()).isEqualTo(1550.0);
        assertThat(content.get(2).get("elo").doubleValue()).isEqualTo(1500.0);
        assertThat(content.get(3).get("elo").doubleValue()).isEqualTo(1450.0);
        assertThat(content.get(4).get("elo").doubleValue()).isEqualTo(1400.0);

        assertThat(content.get(0).get("provisional").booleanValue()).isFalse();
        assertThat(content.get(1).get("provisional").booleanValue()).isFalse();
        assertThat(content.get(2).get("provisional").booleanValue()).isTrue();
        assertThat(content.get(3).get("provisional").booleanValue()).isTrue();
        assertThat(content.get(4).get("provisional").booleanValue()).isTrue();

        assertThat(content.get(0).get("setup").textValue()).isEqualTo("Setup A");
        assertThat(content.get(0).get("punchline").textValue()).isEqualTo("Punchline A");
        assertThat(content.get(0).get("candidateId").longValue()).isEqualTo(id1);
    }

    // -------------------------------------------------------------------------
    // pagination: stable order across pages, no duplicates

    @Test
    void paginationYieldsStableOrderAcrossPages() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = createCandidate(OWNER, "Setup " + i, "Punchline " + i);
            createRating(OWNER, id, 1600.0 - i * 10.0, 5);
        }

        ArenaHttpClient http = authenticatedClient();
        var response0 = http.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=0&size=5");
        var response1 = http.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=1&size=5");

        assertThat(response0.statusCode()).isEqualTo(200);
        assertThat(response1.statusCode()).isEqualTo(200);

        JsonNode json0 = MAPPER.readTree(response0.body());
        JsonNode json1 = MAPPER.readTree(response1.body());
        JsonNode content0 = json0.get("content");
        JsonNode content1 = json1.get("content");

        assertThat(content0).hasSize(5);
        assertThat(content1).hasSize(5);

        // page 0: elos 1600, 1590, 1580, 1570, 1560 (descending)
        assertThat(content0.get(0).get("elo").doubleValue()).isEqualTo(1600.0);
        assertThat(content0.get(4).get("elo").doubleValue()).isEqualTo(1560.0);
        // page 1: elos 1550, 1540, 1530, 1520, 1510 (descending)
        assertThat(content1.get(0).get("elo").doubleValue()).isEqualTo(1550.0);
        assertThat(content1.get(4).get("elo").doubleValue()).isEqualTo(1510.0);

        // last of page 0 must be strictly higher than first of page 1
        assertThat(content0.get(4).get("elo").doubleValue())
                .isGreaterThan(content1.get(0).get("elo").doubleValue());

        Set<Long> ids0 = new HashSet<>();
        Set<Long> ids1 = new HashSet<>();
        content0.forEach(node -> ids0.add(node.get("candidateId").longValue()));
        content1.forEach(node -> ids1.add(node.get("candidateId").longValue()));
        assertThat(ids0).doesNotContainAnyElementsOf(ids1);

        assertThat(json0.get("totalElements").longValue()).isEqualTo(10);
    }

    // -------------------------------------------------------------------------
    // authorization: unauthenticated request → 401, data not public

    @Test
    void unauthenticatedRankingRequestReturns401() throws Exception {
        ArenaHttpClient anonymous = new ArenaHttpClient(port);
        anonymous.get("/api/auth/session");

        var response = anonymous.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=0&size=20");

        assertThat(response.statusCode()).isEqualTo(401);
    }

    // -------------------------------------------------------------------------
    // authorization: ranking of another owner is not visible

    @Test
    void otherOwnerRatingsAreNotVisible() throws Exception {
        long otherId = createCandidate(OTHER_OWNER, "Other Setup", "Other Punchline");
        createRating(OTHER_OWNER, otherId, 1600.0, 10);

        ArenaHttpClient http = authenticatedClient();
        var response = http.get("/api/arena/rankings/me?rankingScope=" + SCOPE + "&page=0&size=20");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("content")).isEmpty();
        assertThat(json.get("totalElements").longValue()).isZero();
    }

    // -------------------------------------------------------------------------
    // regression: a real vote recorded via POST /vote must be visible when the ranking is
    // read WITHOUT an explicit rankingScope query param (relying on the controller default).
    // This is the exact bug class that let the ranking appear permanently empty: the vote
    // path and the read path computed/defaulted to two different scope strings.

    @Test
    void voteCastViaApiIsVisibleInRankingReadWithoutExplicitScopeParam() throws Exception {
        long candidateAId = createCandidate(OWNER, "Setup A", "Punchline A", "group-a");
        long candidateBId = createCandidate(OWNER, "Setup B", "Punchline B", "group-b");

        java.util.UUID duelId = java.util.UUID.randomUUID();
        arenaDuelRepository.saveAndFlush(new ArenaDuel(
                duelId, OWNER, ArenaMode.ARENA_JOKES, candidateAId, candidateBId, NOW));

        ArenaHttpClient http = authenticatedClient();
        var voteResponse = http.postJson(
                "/api/arena/duels/" + duelId + "/vote",
                "{\"candidateAId\":" + candidateAId + ",\"candidateBId\":" + candidateBId
                        + ",\"result\":\"A_WINS\"}");
        assertThat(voteResponse.statusCode()).isEqualTo(204);

        // No rankingScope param here: must fall back to the controller default, which must
        // match whatever scope the vote was actually recorded under.
        var response = http.get("/api/arena/rankings/me?page=0&size=20");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = MAPPER.readTree(response.body());
        JsonNode content = json.get("content");
        assertThat(content).hasSize(2);
        assertThat(json.get("totalElements").longValue()).isEqualTo(2);

        Set<Long> returnedIds = new HashSet<>();
        content.forEach(node -> returnedIds.add(node.get("candidateId").longValue()));
        assertThat(returnedIds).containsExactlyInAnyOrder(candidateAId, candidateBId);
    }
}
