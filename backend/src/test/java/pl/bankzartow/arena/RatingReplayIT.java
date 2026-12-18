package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for RatingReplayService (task T-043).
 *
 * Verifies that replaying the joke_comparison history in sequence order
 * produces bit-identical user_joke_rating rows as the incremental path
 * through VoteTransactor.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class RatingReplayIT {

    private static final String OWNER = "replay-test@example.com";
    private static final String SCOPE = "pl-jokes-v1";
    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private UserJokeRatingRepository ratingRepository;
    @Autowired
    private VoteTransactor voteTransactor;
    @Autowired
    private RatingReplayService replayService;

    @BeforeEach
    void clearData() {
        ratingRepository.deleteAll();
        comparisonRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // replay produces bit-identical ratings for 24 duels with all 5 outcomes

    @Test
    void replayProducesBitIdenticalRatingsToIncrementalUpdates() {
        long[] ids = createFiveCandidates();
        recordTwentyFourDuels(ids);

        Map<Long, UserJokeRating> before = loadRatings();
        assertThat(before).as("ratings must exist before replay").isNotEmpty();

        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);

        Map<Long, UserJokeRating> after = loadRatings();
        assertRatingsEqual(before, after);
    }

    // -------------------------------------------------------------------------
    // second replay call produces the same result as the first

    @Test
    void replayIsIdempotent() {
        long[] ids = createFiveCandidates();
        recordTwentyFourDuels(ids);

        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);
        Map<Long, UserJokeRating> afterFirst = loadRatings();

        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);
        Map<Long, UserJokeRating> afterSecond = loadRatings();

        assertRatingsEqual(afterFirst, afterSecond);
    }

    // -------------------------------------------------------------------------
    // helpers

    private long[] createFiveCandidates() {
        long[] ids = new long[5];
        for (int i = 0; i < 5; i++) {
            JokeCandidate c = new JokeCandidate(
                    OWNER, null, "group-replay-" + i,
                    "Setup " + i, "Punchline " + i,
                    "pl", CandidateOrigin.USER_CREATED,
                    CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                    null, null, null, null, NOW);
            ids[i] = candidateRepository.saveAndFlush(c).getId();
        }
        return ids;
    }

    /**
     * Records 24 duels across 5 candidates using all 5 ComparisonResult values.
     * The mix is deterministic so the test is repeatable.
     */
    private void recordTwentyFourDuels(long[] c) {
        // 24 votes: each pair appears at least twice, covering all 5 outcomes
        vote(c[0], c[1], ComparisonResult.A_WINS);
        vote(c[0], c[2], ComparisonResult.B_WINS);
        vote(c[1], c[2], ComparisonResult.EQUALLY_FUNNY);
        vote(c[2], c[3], ComparisonResult.A_WINS);
        vote(c[3], c[4], ComparisonResult.BOTH_UNFUNNY);
        vote(c[0], c[4], ComparisonResult.A_WINS);
        vote(c[1], c[3], ComparisonResult.B_WINS);
        vote(c[2], c[4], ComparisonResult.A_WINS);
        vote(c[0], c[3], ComparisonResult.EQUALLY_FUNNY);
        vote(c[1], c[4], ComparisonResult.A_WINS);
        vote(c[0], c[1], ComparisonResult.B_WINS);
        vote(c[2], c[3], ComparisonResult.BOTH_UNFUNNY);
        vote(c[3], c[4], ComparisonResult.A_WINS);
        vote(c[0], c[2], ComparisonResult.A_WINS);
        vote(c[1], c[3], ComparisonResult.EQUALLY_FUNNY);
        vote(c[2], c[4], ComparisonResult.SKIPPED);
        vote(c[0], c[4], ComparisonResult.B_WINS);
        vote(c[1], c[2], ComparisonResult.A_WINS);
        vote(c[3], c[4], ComparisonResult.BOTH_UNFUNNY);
        vote(c[0], c[3], ComparisonResult.B_WINS);
        vote(c[1], c[4], ComparisonResult.EQUALLY_FUNNY);
        vote(c[2], c[3], ComparisonResult.A_WINS);
        vote(c[0], c[1], ComparisonResult.EQUALLY_FUNNY);
        vote(c[1], c[4], ComparisonResult.B_WINS);
    }

    private void vote(long aId, long bId, ComparisonResult result) {
        JokeCandidate a = candidateRepository.findById(aId).orElseThrow();
        JokeCandidate b = candidateRepository.findById(bId).orElseThrow();
        voteTransactor.applyVote(UUID.randomUUID(), OWNER, a, b,
                new VoteRequest(aId, bId, result, null), ArenaMode.ARENA_JOKES, NOW);
    }

    private Map<Long, UserJokeRating> loadRatings() {
        return ratingRepository.findByOwnerUserIdAndRankingScope(OWNER, SCOPE)
                .stream()
                .collect(Collectors.toMap(UserJokeRating::getCandidateId, Function.identity()));
    }

    private void assertRatingsEqual(Map<Long, UserJokeRating> expected,
                                    Map<Long, UserJokeRating> actual) {
        assertThat(actual.keySet())
                .as("same set of candidates must be rated")
                .isEqualTo(expected.keySet());

        for (Long candidateId : expected.keySet()) {
            UserJokeRating exp = expected.get(candidateId);
            UserJokeRating act = actual.get(candidateId);
            String ctx = "candidate " + candidateId;

            assertThat(act.getElo().compareTo(exp.getElo()))
                    .as("elo bit-identical for " + ctx)
                    .isZero();
            assertThat(act.getWins())
                    .as("wins for " + ctx)
                    .isEqualTo(exp.getWins());
            assertThat(act.getLosses())
                    .as("losses for " + ctx)
                    .isEqualTo(exp.getLosses());
            assertThat(act.getDraws())
                    .as("draws for " + ctx)
                    .isEqualTo(exp.getDraws());
            assertThat(act.getComparisonCount())
                    .as("comparisonCount for " + ctx)
                    .isEqualTo(exp.getComparisonCount());
            assertThat(act.getNegativeCount())
                    .as("negativeCount for " + ctx)
                    .isEqualTo(exp.getNegativeCount());
        }
    }
}
