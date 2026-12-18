package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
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
 * Verifies that no Arena HTTP response contains the config label, model name,
 * or prompt version stored internally on JokeCandidate or config_experiment_trial
 * rows (T-061 acceptance criterion "żadna odpowiedź API Areny nie zawiera etykiety,
 * modelu ani wersji promptu").
 *
 * <p>Sends real HTTP requests using ArenaHttpClient and asserts the JSON body
 * does not contain any of the internal field names or the specific sentinel values
 * used for model and prompt version.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class ArenaApiContractIT {

    private static final String OWNER = AuthTestFixtures.EMAIL;
    private static final String SECRET_MODEL = "model-should-not-appear-99";
    private static final String SECRET_PROMPT_VERSION = "prompt-version-should-not-appear";
    private static final String SECRET_CONFIG_LABEL = "config-label-must-not-leak";
    private static final String SETUP = "Dlaczego robot się poci?";
    private static final String SETUP_GROUP = "dlaczego robot się poci?pl";

    @LocalServerPort
    private int port;

    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private ArenaDuelRepository duelRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private UserJokeRatingRepository ratingRepository;
    @Autowired
    private ConfigExperimentTrialRepository trialRepository;
    @Autowired
    private ConfigExperimentOccurrenceRepository occurrenceRepository;
    @Autowired
    private ConfigExperimentResultRepository resultRepository;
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
        duelRepository.deleteAll();
        resultRepository.deleteAll();
        occurrenceRepository.deleteAll();
        trialRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    @Test
    void createDuelResponseDoesNotLeakInternalMetadata() throws Exception {
        // Create candidates with explicit internal metadata that must NOT appear in responses.
        saveCandidate("Puenta A — testowa", SECRET_MODEL, SECRET_PROMPT_VERSION);
        saveCandidate("Puenta B — testowa", SECRET_MODEL, SECRET_PROMPT_VERSION);

        // Create experiment trial with a config label that must NOT appear in responses.
        ConfigExperimentTrial trial = new ConfigExperimentTrial();
        trial.setTrialId(java.util.UUID.randomUUID());
        trial.setOwnerUserId(OWNER);
        trial.setIntroHash("hash-intro");
        trial.setOriginalPunchlineHash("hash-punchline");
        trial.setConfigLabel(SECRET_CONFIG_LABEL);
        trial.setStatus(ConfigExperimentTrialStatus.PENDING);
        trial.setCreatedAt(Instant.now());
        trialRepository.save(trial);

        ArenaHttpClient http = authenticatedClient();
        var duelResp = http.postJson("/api/arena/duels", "{\"mode\":\"ARENA_PUNCHLINES\"}");
        assertThat(duelResp.statusCode()).as("duel creation must succeed").isEqualTo(200);

        String body = duelResp.body();
        assertFieldAbsent(body, "\"model\"", SECRET_MODEL);
        assertFieldAbsent(body, "\"promptVersion\"", SECRET_PROMPT_VERSION);
        assertFieldAbsent(body, "\"configLabel\"", SECRET_CONFIG_LABEL);
    }

    @Test
    void rankingResponseDoesNotLeakInternalMetadata() throws Exception {
        long aId = saveCandidate("Puenta A — ranking", SECRET_MODEL, SECRET_PROMPT_VERSION);
        long bId = saveCandidate("Puenta B — ranking", SECRET_MODEL, SECRET_PROMPT_VERSION);

        // Record a vote so the ranking is populated.
        java.util.UUID duelId = java.util.UUID.randomUUID();
        duelRepository.save(new ArenaDuel(duelId, OWNER, ArenaMode.ARENA_PUNCHLINES,
                aId, bId, Instant.now()));
        comparisonRepository.saveAndFlush(new JokeComparison(
                duelId, OWNER, aId, bId,
                ArenaMode.ARENA_PUNCHLINES, "pl-punchlines-v1", "pl", SETUP_GROUP,
                ComparisonResult.A_WINS, null, Instant.now(), "elo-v1"));
        // Seed the rating rows directly so we don't need to replay via VoteTransactor.
        UserJokeRating rA = new UserJokeRating(OWNER, "pl-punchlines-v1", aId,
                new java.math.BigDecimal("1520.0"), Instant.now(), "elo-v1");
        rA.setWins(1);
        rA.setComparisonCount(1);
        UserJokeRating rB = new UserJokeRating(OWNER, "pl-punchlines-v1", bId,
                new java.math.BigDecimal("1480.0"), Instant.now(), "elo-v1");
        rB.setLosses(1);
        rB.setComparisonCount(1);
        ratingRepository.saveAll(List.of(rA, rB));

        ArenaHttpClient http = authenticatedClient();
        var rankingResp = http.get("/api/arena/rankings/me?rankingScope=pl-punchlines-v1");
        assertThat(rankingResp.statusCode()).isEqualTo(200);

        String body = rankingResp.body();
        assertFieldAbsent(body, "\"model\"", SECRET_MODEL);
        assertFieldAbsent(body, "\"promptVersion\"", SECRET_PROMPT_VERSION);
        assertFieldAbsent(body, "\"configLabel\"", SECRET_CONFIG_LABEL);
    }

    // -------------------------------------------------------------------------
    // Helpers

    private ArenaHttpClient authenticatedClient() throws Exception {
        ArenaHttpClient http = new ArenaHttpClient(port);
        http.loginViaMagicLink(tokenService.issue().token());
        return http;
    }

    private long saveCandidate(String punchline, String model, String promptVersion) {
        JokeCandidate c = new JokeCandidate(
                OWNER, null, SETUP_GROUP,
                SETUP, punchline,
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "gen-contract-1", model, promptVersion,
                CandidateWriteService.computeContentHash(SETUP, punchline),
                Instant.now());
        return candidateRepository.saveAndFlush(c).getId();
    }

    private static void assertFieldAbsent(String json, String fieldName, String fieldValue) {
        assertThat(json)
                .as("Arena response must not contain key " + fieldName)
                .doesNotContain(fieldName);
        assertThat(json)
                .as("Arena response must not contain value " + fieldValue)
                .doesNotContain(fieldValue);
    }
}
