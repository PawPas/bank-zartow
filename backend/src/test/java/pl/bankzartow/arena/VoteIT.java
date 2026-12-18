package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
 * Integration tests for POST /api/arena/duels/{duelId}/vote (task T-042).
 * Covers atomicity, idempotency, authorization, and all ComparisonResult branches.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class VoteIT {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final String OWNER = AuthTestFixtures.EMAIL;
    private static final String OTHER_OWNER = "other@example.test";
    private static final String SCOPE = "pl-jokes-v1";
    private static final String RATING_VERSION = "elo-v1";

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

    private long createCandidate(String owner) {
        JokeCandidate c = new JokeCandidate(
                owner, null, "group-test",
                "Setup testu", "Puenta testu",
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private long createCandidateB(String owner) {
        JokeCandidate c = new JokeCandidate(
                owner, null, "group-test-b",
                "Setup B", "Puenta B",
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private long createPunchlinesCandidate(String owner, String setupGroupId, String punchline) {
        JokeCandidate c = new JokeCandidate(
                owner, null, setupGroupId,
                "Wspólny wstęp", punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private void registerArenaDuel(UUID duelId, String ownerUserId, ArenaMode mode,
                                   long aId, long bId) {
        arenaDuelRepository.saveAndFlush(
                new ArenaDuel(duelId, ownerUserId, mode, aId, bId, NOW));
    }

    private String voteBody(long aId, long bId, String result) {
        return "{\"candidateAId\":" + aId + ",\"candidateBId\":" + bId
                + ",\"result\":\"" + result + "\"}";
    }

    // -------------------------------------------------------------------------
    // Elo update: A_WINS from 1500 vs 1500 → 1516 / 1484

    @Test
    void aWinsUpdatesEloFrom1500to1516And1484() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(204);
        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        UserJokeRating ratingB = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, bId).orElseThrow();
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1516.0));
        assertThat(ratingB.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1484.0));
        assertThat(ratingA.getWins()).isEqualTo(1);
        assertThat(ratingA.getLosses()).isZero();
        assertThat(ratingB.getWins()).isZero();
        assertThat(ratingB.getLosses()).isEqualTo(1);
        assertThat(ratingA.getComparisonCount()).isEqualTo(1);
        assertThat(ratingB.getComparisonCount()).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // SKIPPED → no UserJokeRating rows created, one JokeComparison with SKIPPED

    @Test
    void skippedDoesNotCreateOrUpdateAnyRating() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "SKIPPED")).statusCode();

        assertThat(status).isEqualTo(204);
        assertThat(ratingRepository.count()).isZero();
        assertThat(comparisonRepository.findByDuelId(duelId)).isPresent();
        assertThat(comparisonRepository.findByDuelId(duelId).get().getResult())
                .isEqualTo(ComparisonResult.SKIPPED);
    }

    // -------------------------------------------------------------------------
    // BOTH_UNFUNNY → negative_count++, elo unchanged (stays 1500)

    @Test
    void bothUnfunnyIncrementsNegativeCountWithoutChangingElo() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "BOTH_UNFUNNY")).statusCode();

        assertThat(status).isEqualTo(204);
        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        UserJokeRating ratingB = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, bId).orElseThrow();
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1500.0));
        assertThat(ratingB.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1500.0));
        assertThat(ratingA.getNegativeCount()).isEqualTo(1);
        assertThat(ratingB.getNegativeCount()).isEqualTo(1);
        assertThat(ratingA.getWins()).isZero();
        assertThat(ratingB.getWins()).isZero();
    }

    // -------------------------------------------------------------------------
    // B_WINS → 1500/1500 → 1484/1516, A losses++, B wins++

    @Test
    void bWinsUpdatesEloFrom1500to1484And1516() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "B_WINS")).statusCode();

        assertThat(status).isEqualTo(204);
        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        UserJokeRating ratingB = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, bId).orElseThrow();
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1484.0));
        assertThat(ratingB.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1516.0));
        assertThat(ratingA.getWins()).isZero();
        assertThat(ratingA.getLosses()).isEqualTo(1);
        assertThat(ratingB.getWins()).isEqualTo(1);
        assertThat(ratingB.getLosses()).isZero();
        assertThat(ratingB.getComparisonCount()).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // EQUALLY_FUNNY → Elo 1500 unchanged (symmetric), draws++ for both

    @Test
    void equallyFunnyLeavesEloUnchangedAndIncrementsDrawsForBoth() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "EQUALLY_FUNNY")).statusCode();

        assertThat(status).isEqualTo(204);
        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        UserJokeRating ratingB = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, bId).orElseThrow();
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1500.0));
        assertThat(ratingB.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1500.0));
        assertThat(ratingA.getDraws()).isEqualTo(1);
        assertThat(ratingB.getDraws()).isEqualTo(1);
        assertThat(ratingA.getWins()).isZero();
        assertThat(ratingB.getWins()).isZero();
        assertThat(ratingA.getComparisonCount()).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Retry with same duelId → second call is no-op, rating not updated twice

    @Test
    void retryWithSameDuelIdDoesNotChangeRatingSecondTime() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();
        String body = voteBody(aId, bId, "A_WINS");

        http.postJson("/api/arena/duels/" + duelId + "/vote", body);
        int secondStatus = http.postJson("/api/arena/duels/" + duelId + "/vote", body).statusCode();

        assertThat(secondStatus).isEqualTo(204);
        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        // Applied once: 1500 + 16 = 1516. If applied twice it would be ~1531.
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1516.0));
        assertThat(comparisonRepository.count())
                .as("only one JokeComparison row for the same duelId")
                .isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Concurrency: two parallel requests for the same duelId → one rating update

    @Test
    void concurrentRequestsWithSameDuelIdResultInOnlyOneRatingUpdate() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        String body = voteBody(aId, bId, "A_WINS");

        // Two clients authenticated as the same user
        ArenaHttpClient http1 = authenticatedClient();
        ArenaHttpClient http2 = authenticatedClient();

        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(2);
        AtomicInteger[] statusCodes = {new AtomicInteger(), new AtomicInteger()};

        ExecutorService pool = Executors.newFixedThreadPool(2);
        pool.submit(() -> {
            try {
                startGate.await();
                statusCodes[0].set(http1.postJson("/api/arena/duels/" + duelId + "/vote", body).statusCode());
            } catch (Exception e) {
                statusCodes[0].set(-1);
            } finally {
                doneLatch.countDown();
            }
        });
        pool.submit(() -> {
            try {
                startGate.await();
                statusCodes[1].set(http2.postJson("/api/arena/duels/" + duelId + "/vote", body).statusCode());
            } catch (Exception e) {
                statusCodes[1].set(-1);
            } finally {
                doneLatch.countDown();
            }
        });

        startGate.countDown();
        assertThat(doneLatch.await(10, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        assertThat(statusCodes[0].get()).isEqualTo(204);
        assertThat(statusCodes[1].get()).isEqualTo(204);

        assertThat(comparisonRepository.count())
                .as("exactly one JokeComparison must exist for the duelId")
                .isEqualTo(1);

        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId).orElseThrow();
        // After exactly one A_WINS from 1500 vs 1500: 1516.0
        assertThat(ratingA.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1516.0));
        assertThat(ratingA.getComparisonCount())
                .as("comparison counted exactly once")
                .isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Authorization: vote on a candidate belonging to another owner → 404

    @Test
    void voteOnCandidateOwnedByOtherUserReturns404() throws Exception {
        long ownCandidate = createCandidate(OWNER);
        long otherCandidate = createCandidate(OTHER_OWNER); // different owner
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, ownCandidate, otherCandidate);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(ownCandidate, otherCandidate, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(404);
        assertThat(ratingRepository.count())
                .as("no rating must be updated when authorization fails")
                .isZero();
        assertThat(comparisonRepository.count())
                .as("no comparison must be recorded when authorization fails")
                .isZero();
    }

    // -------------------------------------------------------------------------
    // Authorization: unauthenticated request → 401

    @Test
    void unauthenticatedVoteReturns401() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID duelId = UUID.randomUUID();
        ArenaHttpClient anonymous = new ArenaHttpClient(port);
        // Bootstrap CSRF cookie but do NOT log in
        anonymous.get("/api/auth/session");

        int status = anonymous.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(401);
        assertThat(ratingRepository.count()).isZero();
    }

    // -------------------------------------------------------------------------
    // ARENA_PUNCHLINES: same setupGroupId + different punchlines → mode=PUNCHLINES, punchlines scope

    @Test
    void voteOnSameGroupDifferentPunchlinesUsesPunchlinesMode() throws Exception {
        long aId = createPunchlinesCandidate(OWNER, "group-punchlines", "Puenta pierwsza");
        long bId = createPunchlinesCandidate(OWNER, "group-punchlines", "Puenta druga");
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_PUNCHLINES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(204);

        JokeComparison comparison = comparisonRepository.findByDuelId(duelId).orElseThrow();
        assertThat(comparison.getArenaMode()).isEqualTo(ArenaMode.ARENA_PUNCHLINES);
        assertThat(comparison.getRankingScope()).isEqualTo("pl-punchlines-v1");

        UserJokeRating ratingA = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, "pl-punchlines-v1", aId).orElseThrow();
        assertThat(ratingA.getElo()).isEqualByComparingTo(java.math.BigDecimal.valueOf(1516.0));

        assertThat(ratingRepository.findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, aId))
                .as("punchlines vote must NOT write to jokes scope")
                .isEmpty();
    }

    // -------------------------------------------------------------------------
    // ARENA_PUNCHLINES: same setupGroupId + identical punchlines → rejected, nothing written

    @Test
    void voteOnSameGroupIdenticalPunchlinesIsRejected() throws Exception {
        long aId = createPunchlinesCandidate(OWNER, "group-punchlines", "Identyczna puenta");
        long bId = createPunchlinesCandidate(OWNER, "group-punchlines", "Identyczna puenta");
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_PUNCHLINES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(422);
        assertThat(comparisonRepository.count())
                .as("no JokeComparison must be written when punchlines are identical")
                .isZero();
        assertThat(ratingRepository.count())
                .as("no UserJokeRating must be written when punchlines are identical")
                .isZero();
    }

    // -------------------------------------------------------------------------
    // DuelNotFoundException: voting on a duelId that was never created → 404

    @Test
    void voteOnUnknownDuelIdReturns404() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        UUID unknownDuelId = UUID.randomUUID(); // no ArenaDuel row for this id
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + unknownDuelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(404);
        assertThat(comparisonRepository.count()).isZero();
        assertThat(ratingRepository.count()).isZero();
    }

    // -------------------------------------------------------------------------
    // DuelCandidateMismatchException: voting with different candidateB than duel registered → 409

    @Test
    void voteWithSubstitutedCandidateReturns409() throws Exception {
        long aId = createCandidate(OWNER);
        long bId = createCandidateB(OWNER);
        // Create a third candidate — the client tries to vote with this instead of bId
        JokeCandidate impostor = new JokeCandidate(
                OWNER, null, "group-impostor",
                "Setup Impostor", "Puenta Impostor",
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, NOW);
        long impostorId = candidateRepository.saveAndFlush(impostor).getId();

        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, impostorId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(409);
        assertThat(comparisonRepository.count())
                .as("no comparison must be written on candidate mismatch")
                .isZero();
        assertThat(ratingRepository.count())
                .as("no rating must be written on candidate mismatch")
                .isZero();
    }

    // -------------------------------------------------------------------------
    // REGRESSION (Problem A): ARENA_JOKES duel with two candidates sharing the same
    // setupGroupId must stay ARENA_JOKES — not silently become ARENA_PUNCHLINES.

    @Test
    void arenaJokesDuelWithSharedSetupGroupIdKeepsJokesMode() throws Exception {
        // Both candidates share setupGroupId — the scenario that previously triggered
        // the bug: deriveMode() would return ARENA_PUNCHLINES for ARENA_JOKES duels.
        long aId = createPunchlinesCandidate(OWNER, "shared-group", "Puenta pierwsza");
        long bId = createPunchlinesCandidate(OWNER, "shared-group", "Puenta druga");
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_JOKES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(204);

        JokeComparison comparison = comparisonRepository.findByDuelId(duelId).orElseThrow();
        assertThat(comparison.getArenaMode())
                .as("ARENA_JOKES duel must stay ARENA_JOKES even when candidates share setupGroupId")
                .isEqualTo(ArenaMode.ARENA_JOKES);
        assertThat(comparison.getRankingScope())
                .as("ranking scope must be jokes, not punchlines")
                .isEqualTo("pl-jokes-v1");

        assertThat(ratingRepository.findByOwnerUserIdAndRankingScopeAndCandidateId(
                OWNER, "pl-jokes-v1", aId))
                .as("rating must exist in jokes scope")
                .isPresent();
        assertThat(ratingRepository.findByOwnerUserIdAndRankingScopeAndCandidateId(
                OWNER, "pl-punchlines-v1", aId))
                .as("rating must NOT exist in punchlines scope for an ARENA_JOKES duel")
                .isEmpty();
    }

    // -------------------------------------------------------------------------
    // Cross-setup vote rejection (T-058 acceptance criterion): a PUNCHLINES duel whose
    // candidates have different setupGroupId must be rejected, without any history/Elo change.

    @Test
    void voteOnPunchlinesDuelWithDifferentSetupGroupIdsIsRejected() throws Exception {
        long aId = createPunchlinesCandidate(OWNER, "group-x", "Puenta X");
        long bId = createPunchlinesCandidate(OWNER, "group-y", "Puenta Y");
        UUID duelId = UUID.randomUUID();
        registerArenaDuel(duelId, OWNER, ArenaMode.ARENA_PUNCHLINES, aId, bId);
        ArenaHttpClient http = authenticatedClient();

        int status = http.postJson("/api/arena/duels/" + duelId + "/vote",
                voteBody(aId, bId, "A_WINS")).statusCode();

        assertThat(status).isEqualTo(422);
        assertThat(comparisonRepository.count())
                .as("no comparison must be written when setupGroupId differs")
                .isZero();
        assertThat(ratingRepository.count())
                .as("no rating must be written when setupGroupId differs")
                .isZero();
    }
}
