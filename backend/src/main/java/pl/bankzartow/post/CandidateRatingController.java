package pl.bankzartow.post;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints for owner rating of joke candidates and the raw rating report (T-094).
 */
@RestController
@RequestMapping("/api/jokes")
class CandidateRatingController {

    private final CandidateRatingService ratingService;

    CandidateRatingController(CandidateRatingService ratingService) {
        this.ratingService = ratingService;
    }

    /**
     * Records or updates the owner's rating for a specific candidate occurrence.
     * Reveals the AI composite score for that occurrence on success.
     */
    @PostMapping("/{jokeId}/candidates/{candidateId}/rating")
    RatingResponse rate(@PathVariable long jokeId,
                         @PathVariable long candidateId,
                         @RequestBody RatingRequest request,
                         Principal principal) {
        int score = request.score() != null ? request.score() : 0;
        UUID resultId;
        try {
            resultId = UUID.fromString(request.resultId() != null ? request.resultId() : "");
        } catch (IllegalArgumentException e) {
            throw new GenerationResultNotFoundException();
        }
        return ratingService.rate(jokeId, candidateId, score, resultId, principal.getName());
    }

    /**
     * Returns all ratings submitted by the authenticated owner.
     * Includes first and current rating pairs for each candidate.
     */
    @GetMapping("/candidates/rating-report")
    List<RatingReportEntry> getRatingReport(Principal principal) {
        return ratingService.getRatingReport(principal.getName());
    }
}
