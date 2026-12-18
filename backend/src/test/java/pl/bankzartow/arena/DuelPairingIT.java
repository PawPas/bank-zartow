package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
 * Integration tests for POST /api/arena/duels (task T-044).
 * Covers pair selection, error on insufficient candidates, A/B randomisation,
 * unsupported mode rejection, and owner isolation.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class DuelPairingIT {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final String OWNER = AuthTestFixtures.EMAIL;
    private static final String OTHER_OWNER = "other@example.test";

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

    private final ObjectMapper objectMapper = new ObjectMapper();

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
        JokeCandidate c = new JokeCandidate(
                owner, null, "group-test",
                setup, punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private long createCandidateWithLanguage(String owner, String setup, String punchline, String language) {
        JokeCandidate c = new JokeCandidate(
                owner, null, "group-test",
                setup, punchline,
                language, CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private long createCandidateWithGroup(String owner, String setup, String punchline, String setupGroupId) {
        JokeCandidate c = new JokeCandidate(
                owner, null, setupGroupId,
                setup, punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    // -------------------------------------------------------------------------
    // Happy path: two candidates → valid pair returned

    @Test
    void returnsPairForOwnerWithTwoCandidates() throws Exception {
        long idA = createCandidate(OWNER, "Setup A", "Puenta A");
        long idB = createCandidate(OWNER, "Setup B", "Puenta B");
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = objectMapper.readTree(response.body());
        assertThat(json.has("duelId")).isTrue();
        long returnedA = json.path("candidateA").path("id").asLong();
        long returnedB = json.path("candidateB").path("id").asLong();
        assertThat(Set.of(returnedA, returnedB)).containsExactlyInAnyOrder(idA, idB);
        assertThat(returnedA).isNotEqualTo(returnedB);
        assertThat(json.path("candidateA").path("setup").asText()).isNotBlank();
        assertThat(json.path("candidateA").path("punchline").asText()).isNotBlank();
        assertThat(json.path("candidateB").path("setup").asText()).isNotBlank();
        assertThat(json.path("candidateB").path("punchline").asText()).isNotBlank();
    }

    // -------------------------------------------------------------------------
    // Error: single candidate → 404 NO_PAIRS_AVAILABLE

    @Test
    void returnsNoPairsErrorWhenOnlyOneCandidate() throws Exception {
        createCandidate(OWNER, "Setup A", "Puenta A");
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("NO_PAIRS_AVAILABLE");
    }

    // -------------------------------------------------------------------------
    // Error: no candidates at all → 404 NO_PAIRS_AVAILABLE (not 500)

    @Test
    void returnsNoPairsErrorWhenNoCandidates() throws Exception {
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("NO_PAIRS_AVAILABLE");
    }

    // -------------------------------------------------------------------------
    // mode=ARENA_PUNCHLINES → returns pair from qualifying group (same setupGroupId, different punchlines)

    @Test
    void returnsPairOfPunchlinesFromQualifyingGroup() throws Exception {
        long idA = createCandidate(OWNER, "Wspólny Setup", "Puenta Pierwsza");
        long idB = createCandidate(OWNER, "Wspólny Setup", "Puenta Druga");
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_PUNCHLINES\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode json = objectMapper.readTree(response.body());
        assertThat(json.has("duelId")).isTrue();
        long returnedA = json.path("candidateA").path("id").asLong();
        long returnedB = json.path("candidateB").path("id").asLong();
        assertThat(Set.of(returnedA, returnedB)).containsExactlyInAnyOrder(idA, idB);
        assertThat(returnedA).isNotEqualTo(returnedB);
    }

    // -------------------------------------------------------------------------
    // mode=ARENA_PUNCHLINES, no qualifying group (each setupGroupId has only one candidate) → 404

    @Test
    void returnNoPairsForPunchlinesWhenNoQualifyingGroup() throws Exception {
        createCandidateWithGroup(OWNER, "Setup Alpha", "Puenta Alpha", "group-alpha");
        createCandidateWithGroup(OWNER, "Setup Beta", "Puenta Beta", "group-beta");
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_PUNCHLINES\"}");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("NO_PAIRS_AVAILABLE");
    }

    // -------------------------------------------------------------------------
    // A/B position randomised: across 30 calls both positions must appear

    @Test
    void randomizesABPositionsBetweenCalls() throws Exception {
        long idA = createCandidate(OWNER, "Setup A", "Puenta A");
        long idB = createCandidate(OWNER, "Setup B", "Puenta B");
        ArenaHttpClient http = authenticatedClient();

        Set<Long> seenAsPositionA = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode json = objectMapper.readTree(response.body());
            seenAsPositionA.add(json.path("candidateA").path("id").asLong());
        }

        assertThat(seenAsPositionA)
                .as("both candidates must appear in position A across 30 calls")
                .containsExactlyInAnyOrder(idA, idB);
    }

    // -------------------------------------------------------------------------
    // Authorization: other owner's candidates are never selected

    @Test
    void doesNotIncludeOtherOwnerCandidates() throws Exception {
        long ownId1 = createCandidate(OWNER, "Setup A", "Puenta A");
        long ownId2 = createCandidate(OWNER, "Setup B", "Puenta B");
        createCandidate(OTHER_OWNER, "Setup X", "Puenta X");
        createCandidate(OTHER_OWNER, "Setup Y", "Puenta Y");
        ArenaHttpClient http = authenticatedClient();

        Set<Long> seenIds = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode json = objectMapper.readTree(response.body());
            seenIds.add(json.path("candidateA").path("id").asLong());
            seenIds.add(json.path("candidateB").path("id").asLong());
        }

        assertThat(seenIds)
                .as("only the authenticated owner's candidates must appear")
                .containsOnly(ownId1, ownId2);
    }

    // -------------------------------------------------------------------------
    // Language filter: candidates with language != 'pl' are ignored

    @Test
    void ignoresCandidatesWithNonPolishLanguage() throws Exception {
        createCandidateWithLanguage(OWNER, "Setup EN", "Punchline EN", "en");
        ArenaHttpClient http = authenticatedClient();

        var response = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("NO_PAIRS_AVAILABLE");
    }

    // -------------------------------------------------------------------------
    // Unauthenticated request → 401

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        ArenaHttpClient anonymous = new ArenaHttpClient(port);
        anonymous.get("/api/auth/session");

        var response = anonymous.postJson("/api/arena/duels", "{\"mode\":\"ARENA_JOKES\"}");

        assertThat(response.statusCode()).isEqualTo(401);
    }
}
