package pl.bankzartow.post;

import java.security.Principal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Records owner ratings for generation_candidate rows, independent of Arena (T-114).
 * Endpoint: POST /api/jokes/{jokeId}/generation-candidates/{candidateId}/rating
 */
@RestController
@RequestMapping("/api/jokes")
class GenerationCandidateRatingController {

    private final GenerationCandidateRatingService ratingService;

    GenerationCandidateRatingController(GenerationCandidateRatingService ratingService) {
        this.ratingService = ratingService;
    }

    @PostMapping("/{jokeId}/generation-candidates/{candidateId}/rating")
    GenerationCandidateRatingResponse rate(
            @PathVariable long jokeId,
            @PathVariable long candidateId,
            @RequestBody GenerationCandidateRatingRequest request,
            Principal principal) {
        int score = request.score() != null ? request.score() : 0;
        return ratingService.rate(jokeId, candidateId, score, principal.getName());
    }
}
