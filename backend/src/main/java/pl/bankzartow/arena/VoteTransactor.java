package pl.bankzartow.arena;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atomic unit of work for a single vote (task T-042).
 *
 * <p>This bean is a separate Spring component so that the @Transactional proxy applies
 * when called from VoteService, allowing the outer non-transactional layer to catch
 * DataIntegrityViolationException (concurrent duplicate duelId) and treat it as an
 * idempotent success without poisoning the calling transaction.
 *
 * <p>K-factor is fixed at 32 for all votes in this service. Configurability of K is
 * out of scope for T-042.
 */
@Service
class VoteTransactor {

    private static final double K = 32.0;
    private static final String RATING_ALGORITHM_VERSION = "elo-v1";

    private final JokeComparisonRepository comparisonRepository;
    private final UserJokeRatingRepository ratingRepository;

    VoteTransactor(JokeComparisonRepository comparisonRepository,
                   UserJokeRatingRepository ratingRepository) {
        this.comparisonRepository = comparisonRepository;
        this.ratingRepository = ratingRepository;
    }

    /**
     * Inserts a JokeComparison and applies the appropriate rating update in one transaction.
     * Flushes the comparison immediately via saveAndFlush so a duplicate duelId triggers a
     * DataIntegrityViolationException here, before any rating rows are touched.
     *
     * <p>SKIPPED: only the comparison row is written; no rating is updated.
     * <p>BOTH_UNFUNNY: negative_count is incremented; Elo is not changed.
     * <p>A_WINS / B_WINS / EQUALLY_FUNNY: Elo is updated via EloRating.update.
     */
    @Transactional
    void applyVote(UUID duelId, String ownerUserId, JokeCandidate a, JokeCandidate b,
                   VoteRequest request, Instant now) {
        String rankingScope = a.getLanguage() + "-jokes-v1";

        JokeComparison comparison = new JokeComparison(
                duelId, ownerUserId, a.getId(), b.getId(),
                ArenaMode.ARENA_JOKES, rankingScope, a.getLanguage(),
                a.getSetupGroupId(), request.result(), request.reason(),
                now, RATING_ALGORITHM_VERSION);
        comparisonRepository.saveAndFlush(comparison);

        if (request.result() == ComparisonResult.SKIPPED) {
            return;
        }

        UserJokeRating ratingA = getOrCreate(ownerUserId, rankingScope, a.getId(), now);
        UserJokeRating ratingB = getOrCreate(ownerUserId, rankingScope, b.getId(), now);

        if (request.result() == ComparisonResult.BOTH_UNFUNNY) {
            ratingA.setNegativeCount(ratingA.getNegativeCount() + 1);
            ratingB.setNegativeCount(ratingB.getNegativeCount() + 1);
        } else {
            EloVote eloVote = switch (request.result()) {
                case A_WINS -> EloVote.A_WINS;
                case B_WINS -> EloVote.B_WINS;
                case EQUALLY_FUNNY -> EloVote.EQUALLY_FUNNY;
                default -> throw new IllegalStateException("unreachable: " + request.result());
            };
            EloRating.Result elo = EloRating.update(
                    ratingA.getElo().doubleValue(),
                    ratingB.getElo().doubleValue(),
                    eloVote, K);
            ratingA.setElo(BigDecimal.valueOf(elo.newRatingA()));
            ratingB.setElo(BigDecimal.valueOf(elo.newRatingB()));
            switch (request.result()) {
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
                default -> throw new IllegalStateException("unreachable: " + request.result());
            }
        }
        ratingA.setComparisonCount(ratingA.getComparisonCount() + 1);
        ratingB.setComparisonCount(ratingB.getComparisonCount() + 1);
        ratingA.setUpdatedAt(now);
        ratingB.setUpdatedAt(now);
    }

    private UserJokeRating getOrCreate(String ownerUserId, String rankingScope,
                                       Long candidateId, Instant now) {
        return ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(ownerUserId, rankingScope, candidateId)
                .orElseGet(() -> ratingRepository.save(new UserJokeRating(
                        ownerUserId, rankingScope, candidateId,
                        BigDecimal.valueOf(EloRating.DEFAULT_INITIAL_RATING), now,
                        RATING_ALGORITHM_VERSION)));
    }
}
