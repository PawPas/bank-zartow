package pl.bankzartow.arena;

import jakarta.validation.constraints.NotNull;

/**
 * Request body for POST /api/arena/duels/{duelId}/vote.
 *
 * <p>candidateAId and candidateBId are supplied by the client for now because T-044
 * (server-side pair selection) does not exist yet. When T-044 is implemented, the
 * server will derive these from the duelId and these fields may be removed.
 *
 * <p>reason is stored as-is for future use (brief §4.2) and not yet acted upon.
 */
public record VoteRequest(
        @NotNull Long candidateAId,
        @NotNull Long candidateBId,
        @NotNull ComparisonResult result,
        String reason) {
}
