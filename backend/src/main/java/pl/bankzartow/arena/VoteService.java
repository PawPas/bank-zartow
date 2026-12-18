package pl.bankzartow.arena;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Application logic for recording an arena vote (task T-042).
 *
 * <p>Authorization: the duelId must correspond to an ArenaDuel owned by the requesting user.
 * If not found or owned by someone else, DuelNotFoundException is thrown (D-AR-1: same
 * exception for both cases to avoid revealing the existence of other users' resources).
 *
 * <p>Candidate consistency: the candidateAId and candidateBId in the request must match
 * (as a set) the candidates recorded in the ArenaDuel. Mismatch → DuelCandidateMismatchException.
 *
 * <p>Mode: taken authoritatively from the ArenaDuel row, never derived from candidate data.
 * This prevents ARENA_JOKES duels from being misclassified as ARENA_PUNCHLINES when both
 * candidates happen to share a setupGroupId.
 *
 * <p>Idempotency: a duelId that was already processed returns without error or a second
 * rating update. The check happens both before the transaction (fast path) and via the
 * unique constraint on joke_comparison.duel_id (concurrent-request path).
 */
@Service
public class VoteService {

    private final ArenaDuelRepository arenaDuelRepository;
    private final JokeCandidateRepository candidateRepository;
    private final JokeComparisonRepository comparisonRepository;
    private final VoteTransactor transactor;
    private final Clock clock;

    public VoteService(ArenaDuelRepository arenaDuelRepository,
                       JokeCandidateRepository candidateRepository,
                       JokeComparisonRepository comparisonRepository,
                       VoteTransactor transactor,
                       Clock clock) {
        this.arenaDuelRepository = arenaDuelRepository;
        this.candidateRepository = candidateRepository;
        this.comparisonRepository = comparisonRepository;
        this.transactor = transactor;
        this.clock = clock;
    }

    public void recordVote(UUID duelId, VoteRequest request, String ownerUserId) {
        ArenaDuel arenaDuel = arenaDuelRepository.findById(duelId)
                .filter(d -> ownerUserId.equals(d.getOwnerUserId()))
                .orElseThrow(() -> new DuelNotFoundException(duelId));

        Set<Long> requestCandidates = Set.of(request.candidateAId(), request.candidateBId());
        Set<Long> duelCandidates = Set.of(arenaDuel.getCandidateAId(), arenaDuel.getCandidateBId());
        if (!requestCandidates.equals(duelCandidates)) {
            throw new DuelCandidateMismatchException();
        }

        JokeCandidate a = loadOwnedCandidate(request.candidateAId(), ownerUserId);
        JokeCandidate b = loadOwnedCandidate(request.candidateBId(), ownerUserId);

        if (comparisonRepository.findByDuelId(duelId).isPresent()) {
            return;
        }

        try {
            transactor.applyVote(duelId, ownerUserId, a, b, request, arenaDuel.getMode(), clock.instant());
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent request with the same duelId won the race and already committed.
            // Treat as idempotent success: the vote is already recorded.
        }
    }

    private JokeCandidate loadOwnedCandidate(Long candidateId, String ownerUserId) {
        return candidateRepository.findById(candidateId)
                .filter(c -> ownerUserId.equals(c.getOwnerUserId()))
                .orElseThrow(() -> new CandidateNotFoundException(candidateId));
    }
}
