package pl.bankzartow.arena;

import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Application logic for recording an arena vote (task T-042).
 *
 * <p>Authorization: both candidates must belong to the requesting user. If either
 * does not exist or belongs to a different owner, CandidateNotFoundException is thrown.
 * The same exception is used for both cases to avoid revealing the existence of other
 * users' resources (D-AR-1).
 *
 * <p>Idempotency: a duelId that was already processed returns without error or a second
 * rating update. The check happens both before the transaction (fast path) and via the
 * unique constraint on joke_comparison.duel_id (concurrent-request path).
 */
@Service
public class VoteService {

    private final JokeCandidateRepository candidateRepository;
    private final JokeComparisonRepository comparisonRepository;
    private final VoteTransactor transactor;
    private final Clock clock;

    public VoteService(JokeCandidateRepository candidateRepository,
                       JokeComparisonRepository comparisonRepository,
                       VoteTransactor transactor,
                       Clock clock) {
        this.candidateRepository = candidateRepository;
        this.comparisonRepository = comparisonRepository;
        this.transactor = transactor;
        this.clock = clock;
    }

    public void recordVote(UUID duelId, VoteRequest request, String ownerUserId) {
        JokeCandidate a = loadOwnedCandidate(request.candidateAId(), ownerUserId);
        JokeCandidate b = loadOwnedCandidate(request.candidateBId(), ownerUserId);

        if (comparisonRepository.findByDuelId(duelId).isPresent()) {
            return;
        }

        try {
            transactor.applyVote(duelId, ownerUserId, a, b, request, clock.instant());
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
