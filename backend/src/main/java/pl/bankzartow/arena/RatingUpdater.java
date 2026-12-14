package pl.bankzartow.arena;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Shared rating mutation logic used by both VoteTransactor (incremental) and
 * RatingReplayService (full replay from history).
 *
 * Extracted as a package-private utility so the two callers stay bit-identical:
 * changing this class changes both paths simultaneously.
 */
final class RatingUpdater {

    static final double K = 32.0;
    static final String ALGORITHM_VERSION = "elo-v1";

    private RatingUpdater() {
    }

    static UserJokeRating getOrCreate(UserJokeRatingRepository repo,
                                      String ownerUserId, String rankingScope,
                                      Long candidateId, Instant now) {
        return repo.findByOwnerUserIdAndRankingScopeAndCandidateId(ownerUserId, rankingScope, candidateId)
                .orElseGet(() -> repo.save(new UserJokeRating(
                        ownerUserId, rankingScope, candidateId,
                        BigDecimal.valueOf(EloRating.DEFAULT_INITIAL_RATING), now,
                        ALGORITHM_VERSION)));
    }

    /**
     * Applies one comparison result to two already-fetched rating rows.
     * Must not be called for {@link ComparisonResult#SKIPPED} — that is the caller's
     * responsibility.
     */
    static void applyResult(UserJokeRating ratingA, UserJokeRating ratingB,
                            ComparisonResult result, Instant now) {
        if (result == ComparisonResult.BOTH_UNFUNNY) {
            ratingA.setNegativeCount(ratingA.getNegativeCount() + 1);
            ratingB.setNegativeCount(ratingB.getNegativeCount() + 1);
        } else {
            EloVote eloVote = switch (result) {
                case A_WINS -> EloVote.A_WINS;
                case B_WINS -> EloVote.B_WINS;
                case EQUALLY_FUNNY -> EloVote.EQUALLY_FUNNY;
                default -> throw new IllegalStateException("unreachable: " + result);
            };
            EloRating.Result elo = EloRating.update(
                    ratingA.getElo().doubleValue(),
                    ratingB.getElo().doubleValue(),
                    eloVote, K);
            ratingA.setElo(BigDecimal.valueOf(elo.newRatingA()));
            ratingB.setElo(BigDecimal.valueOf(elo.newRatingB()));
            switch (result) {
                case A_WINS -> {
                    ratingA.setWins(ratingA.getWins() + 1);
                    ratingB.setLosses(ratingB.getLosses() + 1);
                }
                case B_WINS -> {
                    ratingB.setWins(ratingB.getWins() + 1);
                    ratingA.setLosses(ratingA.getLosses() + 1);
                }
                case EQUALLY_FUNNY -> {
                    ratingA.setDraws(ratingA.getDraws() + 1);
                    ratingB.setDraws(ratingB.getDraws() + 1);
                }
                default -> throw new IllegalStateException("unreachable: " + result);
            }
        }
        ratingA.setComparisonCount(ratingA.getComparisonCount() + 1);
        ratingB.setComparisonCount(ratingB.getComparisonCount() + 1);
        ratingA.setUpdatedAt(now);
        ratingB.setUpdatedAt(now);
    }
}
