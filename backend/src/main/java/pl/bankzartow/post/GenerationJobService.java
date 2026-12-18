package pl.bankzartow.post;

import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GenerationJobService {

    private final GenerationJobRepository repository;

    GenerationJobService(GenerationJobRepository repository) {
        this.repository = repository;
    }

    /**
     * Returns the existing RUNNING job for the given key if present; otherwise creates a new
     * RUNNING job and returns it. Handles a concurrent-creation race via the unique partial
     * index (retries the find on DataIntegrityViolationException).
     */
    @Transactional
    GenerationJob startOrFindRunning(String newGenerationId, long jokeId, String ownerUserId,
                                     String inputVersionHash, Instant startedAt) {
        Optional<GenerationJob> existing = repository.findFirstByJokeIdAndOwnerUserIdAndInputVersionHashAndStatus(
                jokeId, ownerUserId, inputVersionHash, GenerationJobStatus.RUNNING);
        if (existing.isPresent()) {
            return existing.get();
        }
        GenerationJob job = new GenerationJob(newGenerationId, jokeId, ownerUserId,
                inputVersionHash, startedAt);
        try {
            return repository.saveAndFlush(job);
        } catch (DataIntegrityViolationException e) {
            return repository.findFirstByJokeIdAndOwnerUserIdAndInputVersionHashAndStatus(
                    jokeId, ownerUserId, inputVersionHash, GenerationJobStatus.RUNNING)
                    .orElseThrow(() -> new IllegalStateException(
                            "Race condition: job not found after constraint violation", e));
        }
    }

    Optional<GenerationJob> findById(String generationId) {
        return repository.findById(generationId);
    }

    @Transactional
    void updateStage(String generationId, String stageName) {
        repository.findById(generationId).ifPresent(job -> {
            job.updateStage(stageName);
            repository.save(job);
        });
    }

    @Transactional
    void markCompleted(String generationId, Instant finishedAt) {
        repository.findById(generationId).ifPresent(job -> {
            job.complete(finishedAt);
            repository.save(job);
        });
    }

    @Transactional
    void markFailed(String generationId, String errorType, Instant finishedAt) {
        repository.findById(generationId).ifPresent(job -> {
            job.fail(errorType, finishedAt);
            repository.save(job);
        });
    }

    @Transactional
    int markAllRunningAsFailed(String errorType, Instant finishedAt) {
        return repository.markAllRunningAsFailed(
                GenerationJobStatus.FAILED, GenerationJobStatus.RUNNING, errorType, finishedAt);
    }
}
