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
    private final DuelPairingService duelPairingService;

    public ArenaController(VoteService voteService, DuelPairingService duelPairingService) {
        this.voteService = voteService;
        this.duelPairingService = duelPairingService;
    }

    /**
     * Selects a random pair of candidates and returns them as a new duel proposal (T-044).
     *
     * <p>The returned duelId is a session token generated server-side. It is not persisted
     * until the user casts a vote via POST /duels/{duelId}/vote.
     */
    @PostMapping("/duels")
    public CreateDuelResponse createDuel(@Valid @RequestBody CreateDuelRequest request,
                                         Principal principal) {
        return duelPairingService.selectPair(request.mode(), principal.getName());
    }

    /**
     * Records the result of one arena duel.
     *
     * <p>duelId in the path is a client-generated UUID that acts as the idempotency key.
     * Repeating the same request with the same duelId returns 204 without updating ratings
     * a second time.
     */
    @PostMapping("/duels/{duelId}/vote")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void vote(@PathVariable UUID duelId,
                     @Valid @RequestBody VoteRequest request,
                     Principal principal) {
        voteService.recordVote(duelId, request, principal.getName());
    }
}
