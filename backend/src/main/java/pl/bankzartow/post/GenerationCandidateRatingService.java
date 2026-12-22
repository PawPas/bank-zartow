package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Records owner ratings for generation_candidate rows (T-114).
 *
 * <p>Validation chain: candidateId → generation_candidate → generation_id →
 * generation_job → jokeId + ownerUserId. No generation_result required.
 *
 * <p>Upsert: each call overwrites the previous score (no "frozen first score").
 * Logs and telemetry must not contain the punchline text.
 */
@Service
class GenerationCandidateRatingService {

    private static final Logger log = LoggerFactory.getLogger(GenerationCandidateRatingService.class);

    private final GenerationCandidateRepository candidateRepository;
    private final GenerationJobService generationJobService;
    private final GenerationCandidateRatingRepository ratingRepository;

    GenerationCandidateRatingService(GenerationCandidateRepository candidateRepository,
                                      GenerationJobService generationJobService,
                                      GenerationCandidateRatingRepository ratingRepository) {
        this.candidateRepository = candidateRepository;
        this.generationJobService = generationJobService;
        this.ratingRepository = ratingRepository;
    }

    GenerationCandidateRatingResponse rate(long jokeId, long candidateId,
                                            int score, String ownerUserId) {
        if (score < 1 || score > 5) {
            throw new InvalidRatingScoreException(score);
        }

        GenerationCandidate candidate = candidateRepository.findById(candidateId)
                .orElseThrow(GenerationCandidateNotFoundException::new);

        GenerationJob job = generationJobService.findById(candidate.getGenerationId())
                .orElseThrow(GenerationCandidateNotFoundException::new);

        if (!job.getOwnerUserId().equals(ownerUserId)) {
            throw new GenerationCandidateNotFoundException();
        }
        if (!job.getJokeId().equals(jokeId)) {
            throw new GenerationCandidateNotFoundException();
        }

        ratingRepository.upsert(candidateId, ownerUserId, score);
        log.debug("Generation candidate rated: candidateId={}, score={}", candidateId, score);
        return new GenerationCandidateRatingResponse(candidateId, score);
    }
}
