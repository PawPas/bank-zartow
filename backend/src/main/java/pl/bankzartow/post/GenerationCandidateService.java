package pl.bankzartow.post;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GenerationCandidateService {

    private final GenerationCandidateRepository repository;
    private final Clock clock;

    GenerationCandidateService(GenerationCandidateRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public GenerationCandidate save(String generationId,
                                    String punchline,
                                    String technique,
                                    String provider,
                                    String model,
                                    String promptVersion) {
        return repository.save(new GenerationCandidate(
                generationId, punchline, technique, provider, model, promptVersion,
                Instant.now(clock)));
    }

    @Transactional
    public GenerationCandidate markRejected(Long id, String stage, String reason) {
        GenerationCandidate candidate = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("GenerationCandidate not found: " + id));
        candidate.markRejected(stage, reason);
        return repository.save(candidate);
    }

    @Transactional
    public int deleteOlderThan(Instant threshold) {
        return repository.deleteByCreatedAtBefore(threshold);
    }
}
