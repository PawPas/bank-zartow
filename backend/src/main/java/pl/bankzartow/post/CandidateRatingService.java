package pl.bankzartow.post;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pl.bankzartow.arena.CandidateStatus;
import pl.bankzartow.arena.JokeCandidateRepository;

/**
 * Handles owner ratings of joke candidate occurrences (T-094).
 *
 * <p>Chain validation for POST rating:
 * principal → generation_result (by resultId) → generation_job (by generationId) → jokeId.
 * candidateId in the path is also verified against generation_result.candidateId.
 * JokeCandidate must exist and not be ARCHIVED (active-candidate check).
 *
 * <p>AI score is revealed only after a successful POST — never in SSE or in the report
 * before the owner has submitted a rating.
 *
 * <p>The upsert uses INSERT ... ON CONFLICT DO UPDATE so concurrent first-time ratings
 * for the same (candidate, owner) are handled atomically without Java-side retry.
 * first_result_id and first_user_score are set once by the INSERT and are never changed
 * by the DO UPDATE clause.
 */
@Service
class CandidateRatingService {

    private final JdbcTemplate jdbc;
    private final JokeCandidateRatingRepository ratingRepository;
    private final GenerationResultService generationResultService;
    private final GenerationJobService generationJobService;
    private final JokeCandidateRepository candidateRepository;

    CandidateRatingService(JdbcTemplate jdbc,
                            JokeCandidateRatingRepository ratingRepository,
                            GenerationResultService generationResultService,
                            GenerationJobService generationJobService,
                            JokeCandidateRepository candidateRepository) {
        this.jdbc = jdbc;
        this.ratingRepository = ratingRepository;
        this.generationResultService = generationResultService;
        this.generationJobService = generationJobService;
        this.candidateRepository = candidateRepository;
    }

    RatingResponse rate(long jokeId, long candidateId, int score,
                         UUID resultId, String ownerUserId) {
        if (score < 1 || score > 5) {
            throw new InvalidRatingScoreException(score);
        }

        GenerationResult result = generationResultService.findById(resultId)
                .orElseThrow(GenerationResultNotFoundException::new);

        if (!result.getOwnerUserId().equals(ownerUserId)) {
            throw new GenerationResultNotFoundException();
        }
        if (result.getCandidateId() != candidateId) {
            throw new GenerationResultNotFoundException();
        }

        GenerationJob job = generationJobService.findById(result.getGenerationId())
                .orElseThrow(GenerationResultNotFoundException::new);
        if (!job.getJokeId().equals(jokeId)) {
            throw new GenerationResultNotFoundException();
        }

        // Active-candidate check: must exist and not be archived/deleted
        var candidateOpt = candidateRepository.findById(candidateId);
        if (candidateOpt.isEmpty() || candidateOpt.get().getStatus() == CandidateStatus.ARCHIVED) {
            throw new GenerationResultNotFoundException();
        }

        Instant now = Instant.now();
        // Atomic upsert: INSERT first time, DO UPDATE on repeat/concurrent submissions.
        // first_result_id and first_user_score are intentionally absent from DO UPDATE
        // so the original first rating is never overwritten.
        jdbc.update("""
                INSERT INTO joke_candidate_rating
                    (id, candidate_id, owner_user_id,
                     first_result_id, first_user_score,
                     result_id, user_score,
                     created_at, updated_at)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (candidate_id, owner_user_id) DO UPDATE
                SET result_id  = EXCLUDED.result_id,
                    user_score = EXCLUDED.user_score,
                    updated_at = EXCLUDED.updated_at
                """,
                candidateId, ownerUserId,
                resultId, score,
                resultId, score,
                Timestamp.from(now), Timestamp.from(now));

        return new RatingResponse(candidateId, resultId.toString(), score,
                result.getAiCompositeScore(), result.getRankerScore(), result.getRankerPosition());
    }

    List<RatingReportEntry> getRatingReport(String ownerUserId) {
        List<JokeCandidateRating> ratings =
                ratingRepository.findByOwnerUserIdOrderByCreatedAtDesc(ownerUserId);
        if (ratings.isEmpty()) {
            return List.of();
        }

        Set<UUID> allResultIds = ratings.stream()
                .flatMap(r -> Stream.of(r.getResultId(), r.getFirstResultId()))
                .collect(Collectors.toSet());
        Map<UUID, GenerationResult> resultMap = generationResultService.findAllById(allResultIds);

        return ratings.stream()
                .map(r -> buildEntry(r, resultMap))
                .collect(Collectors.toList());
    }

    private static RatingReportEntry buildEntry(JokeCandidateRating r,
                                                  Map<UUID, GenerationResult> resultMap) {
        GenerationResult current = resultMap.get(r.getResultId());
        GenerationResult first = resultMap.get(r.getFirstResultId());

        RatingReportEntry.FirstEntry firstEntry = new RatingReportEntry.FirstEntry(
                r.getFirstResultId().toString(),
                r.getFirstUserScore(),
                first != null ? first.getAiCompositeScore() : null,
                first != null ? first.getGenerationId() : null,
                first != null ? first.getPosition() : null,
                first != null ? first.getPipelineMode() : null,
                first != null ? first.getCriticModel() : null,
                first != null ? first.getCriticPromptVersion() : null);

        return new RatingReportEntry(
                r.getCandidateId(),
                r.getResultId().toString(),
                r.getUserScore(),
                current != null ? current.getAiCompositeScore() : null,
                r.getCreatedAt(),
                r.getUpdatedAt(),
                current != null ? current.getGenerationId() : null,
                current != null ? current.getPosition() : null,
                current != null ? current.getPipelineMode() : null,
                current != null ? current.getCriticModel() : null,
                current != null ? current.getCriticPromptVersion() : null,
                firstEntry);
    }
}
