package pl.bankzartow.post;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.common.GenerationCandidateLookup;

@Service
public class GenerationCandidateService implements GenerationCandidateLookup {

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
    public GenerationCandidate saveRejected(String generationId,
                                            String punchline,
                                            String technique,
                                            String provider,
                                            String model,
                                            String promptVersion,
                                            String stage,
                                            String reason) {
        GenerationCandidate candidate = new GenerationCandidate(
                generationId, punchline, technique, provider, model, promptVersion,
                Instant.now(clock));
        candidate.markRejected(stage, reason);
        return repository.save(candidate);
    }

    @Transactional
    public void updateCompositeScore(Long id, Double score) {
        GenerationCandidate candidate = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("GenerationCandidate not found: " + id));
        candidate.setAiCompositeScore(score);
        repository.save(candidate);
    }

    @Transactional
    public void updateRankerScore(Long id, Integer score, Integer position) {
        GenerationCandidate candidate = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("GenerationCandidate not found: " + id));
        candidate.setRankerScore(score);
        candidate.setRankerPosition(position);
        repository.save(candidate);
    }

    @Transactional
    public int deleteOlderThan(Instant threshold) {
        return repository.deleteByCreatedAtBefore(threshold);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findPunchlineContent(Long candidateId) {
        return repository.findById(candidateId).map(GenerationCandidate::getPunchline);
    }
}
