package pl.bankzartow.arena;

import java.time.Instant;
import java.util.List;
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
 * <p>Rating mutation logic lives in {@link RatingUpdater} and is shared with
 * {@link RatingReplayService} to guarantee bit-identical results.
 *
 * <p>Mode is passed in as a parameter (sourced from ArenaDuel by VoteService).
 * It is never derived from candidate data to avoid misclassifying ARENA_JOKES duels
 * where both candidates happen to share a setupGroupId.
 */
@Service
class VoteTransactor {

    private final JokeCandidateRepository candidateRepository;
    private final JokeComparisonRepository comparisonRepository;
    private final UserJokeRatingRepository ratingRepository;

    VoteTransactor(JokeCandidateRepository candidateRepository,
                   JokeComparisonRepository comparisonRepository,
                   UserJokeRatingRepository ratingRepository) {
        this.candidateRepository = candidateRepository;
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
     *
     * <p>For ARENA_PUNCHLINES: validates that candidates share a non-null setupGroupId
     * and have different punchline text. This is a defence-in-depth check — the primary
     * mode authority is the ArenaDuel row (see VoteService).
     */
    @Transactional
    void applyVote(UUID duelId, String ownerUserId, JokeCandidate a, JokeCandidate b,
                   VoteRequest request, ArenaMode mode, Instant now) {
        // Retention and voting lock candidates in ID order, so a stale duel cannot
        // create history for a candidate that was already deleted or archived.
        List<JokeCandidate> locked = candidateRepository.lockCandidates(List.of(a.getId(), b.getId()));
        a = requireActive(locked, a.getId(), ownerUserId);
        b = requireActive(locked, b.getId(), ownerUserId);

        if (mode == ArenaMode.ARENA_PUNCHLINES) {
            String sgA = a.getSetupGroupId();
            String sgB = b.getSetupGroupId();
            if (sgA == null || !sgA.equals(sgB)) {
                throw new CrossSetupVoteException();
            }
            if (a.getPunchline().equals(b.getPunchline())) {
                throw new IdenticalPunchlinesException();
            }
        }

        String rankingScope = RankingScopes.scopeFor(mode, a.getLanguage());
        String setupGroupId = mode == ArenaMode.ARENA_PUNCHLINES ? a.getSetupGroupId() : null;

        JokeComparison comparison = new JokeComparison(
                duelId, ownerUserId, a.getId(), b.getId(),
                mode, rankingScope, a.getLanguage(),
                setupGroupId, request.result(), request.reason(),
                now, RatingUpdater.ALGORITHM_VERSION);
        comparisonRepository.saveAndFlush(comparison);

        if (request.result() == ComparisonResult.SKIPPED) {
            return;
        }

        UserJokeRating ratingA = RatingUpdater.getOrCreate(ratingRepository, ownerUserId, rankingScope, a.getId(), now);
        UserJokeRating ratingB = RatingUpdater.getOrCreate(ratingRepository, ownerUserId, rankingScope, b.getId(), now);
        RatingUpdater.applyResult(ratingA, ratingB, request.result(), now);
    }

    private static JokeCandidate requireActive(List<JokeCandidate> locked, Long id, String ownerUserId) {
        return locked.stream()
                .filter(c -> id.equals(c.getId()) && ownerUserId.equals(c.getOwnerUserId())
                        && c.getStatus() != CandidateStatus.ARCHIVED)
                .findFirst()
                .orElseThrow(() -> new CandidateNotFoundException(id));
    }
}
