package pl.bankzartow.arena;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rebuilds user_joke_rating from scratch by replaying the joke_comparison history
 * in sequence order (epic E-AR, task T-043).
 *
 * This is an internal service: it is not exposed as a public REST endpoint.
 * Rating mutation logic is shared with VoteTransactor via {@link RatingUpdater}
 * to guarantee bit-identical results.
 */
@Service
class RatingReplayService {

    private final JokeComparisonRepository comparisonRepository;
    private final UserJokeRatingRepository ratingRepository;

    RatingReplayService(JokeComparisonRepository comparisonRepository,
                        UserJokeRatingRepository ratingRepository) {
        this.comparisonRepository = comparisonRepository;
        this.ratingRepository = ratingRepository;
    }

    /**
     * Deletes all UserJokeRating rows for the given (ownerUserId, rankingScope) pair,
     * then rebuilds them by replaying each JokeComparison in sequence order.
     *
     * Idempotent: calling this method multiple times with the same arguments produces
     * the same result. SKIPPED comparisons are skipped, matching VoteTransactor behaviour.
     */
    @Transactional
    void replayRatingsForOwnerAndScope(String ownerUserId, String rankingScope) {
        List<UserJokeRating> existing = ratingRepository.findByOwnerUserIdAndRankingScope(ownerUserId, rankingScope);
        ratingRepository.deleteAll(existing);
        ratingRepository.flush();

        List<JokeComparison> comparisons = comparisonRepository
                .findByOwnerUserIdAndRankingScopeOrderBySequenceAsc(ownerUserId, rankingScope);

        Instant replayTimestamp = Instant.now();
        for (JokeComparison c : comparisons) {
            if (c.getResult() == ComparisonResult.SKIPPED) {
                continue;
            }
            UserJokeRating ratingA = RatingUpdater.getOrCreate(
                    ratingRepository, ownerUserId, rankingScope, c.getCandidateAId(), replayTimestamp);
            UserJokeRating ratingB = RatingUpdater.getOrCreate(
                    ratingRepository, ownerUserId, rankingScope, c.getCandidateBId(), replayTimestamp);
            RatingUpdater.applyResult(ratingA, ratingB, c.getResult(), replayTimestamp);
        }
    }
}
