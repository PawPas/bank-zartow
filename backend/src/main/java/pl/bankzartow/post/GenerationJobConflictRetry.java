package pl.bankzartow.post;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles the second read in the unique-constraint race: runs in its own transaction
 * so a rollback-only state from the failed INSERT doesn't prevent the subsequent SELECT.
 */
@Component
class GenerationJobConflictRetry {

    private final GenerationJobRepository repository;

    GenerationJobConflictRetry(GenerationJobRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    GenerationJob findRunning(long jokeId, String ownerUserId, String inputVersionHash,
                              DataIntegrityViolationException cause) {
        return repository.findFirstByJokeIdAndOwnerUserIdAndInputVersionHashAndStatus(
                        jokeId, ownerUserId, inputVersionHash, GenerationJobStatus.RUNNING)
                .orElseThrow(() -> new IllegalStateException(
                        "Race condition: job not found after constraint violation", cause));
    }
}
