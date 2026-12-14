package pl.bankzartow.arena;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP endpoints for the Arena feature (epic E-AR).
 *
 * <p>All /api/** paths require a session (SecurityConfig). State-changing endpoints
 * are CSRF-protected by the global filter chain.
 */
@RestController
@RequestMapping("/api/arena")
public class ArenaController {

    private final VoteService voteService;

    public ArenaController(VoteService voteService) {
        this.voteService = voteService;
    }

    /**
     * Records the result of one arena duel.
     *
     * <p>duelId in the path is a client-generated UUID that acts as the idempotency key.
     * Repeating the same request with the same duelId returns 204 without updating ratings
     * a second time.
     *
     * <p>candidateAId and candidateBId are part of the request body because T-044
     * (server-side pair selection) is not yet implemented. When T-044 ships these fields
     * will be derived from the duelId on the server side.
     */
    @PostMapping("/duels/{duelId}/vote")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void vote(@PathVariable UUID duelId,
                     @Valid @RequestBody VoteRequest request,
                     Principal principal) {
        voteService.recordVote(duelId, request, principal.getName());
    }
}
