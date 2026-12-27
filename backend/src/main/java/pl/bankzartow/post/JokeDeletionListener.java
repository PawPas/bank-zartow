package pl.bankzartow.post;

import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.JokeDeletedEvent;

/**
 * Cleans up generation data (generation_candidate, generation_job) when a joke is deleted (T-127).
 *
 * <p>Runs synchronously in the same transaction as the deletion, so a failure here
 * rolls back the entire operation including the joke row itself.
 *
 * <p>generation_telemetry rows are intentionally untouched: they contain no joke text,
 * only pipeline metrics.
 */
@Component("postJokeDeletionListener")
class JokeDeletionListener {

    private final GenerationJobRepository generationJobRepository;
    private final GenerationCandidateRepository generationCandidateRepository;

    JokeDeletionListener(GenerationJobRepository generationJobRepository,
                         GenerationCandidateRepository generationCandidateRepository) {
        this.generationJobRepository = generationJobRepository;
        this.generationCandidateRepository = generationCandidateRepository;
    }

    @EventListener
    void onJokeDeleted(JokeDeletedEvent event) {
        List<GenerationJob> jobs = generationJobRepository.findByJokeId(event.jokeId());
        if (jobs.isEmpty()) {
            return;
        }

        List<String> generationIds = jobs.stream().map(GenerationJob::getGenerationId).toList();
        generationCandidateRepository.deleteByGenerationIdIn(generationIds);
        generationJobRepository.deleteAll(jobs);
    }
}
