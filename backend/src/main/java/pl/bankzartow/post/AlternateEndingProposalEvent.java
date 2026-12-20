package pl.bankzartow.post;

/**
 * SSE event data for a single alternate-ending proposal.
 *
 * <p>Sent as {@code event: proposal} with JSON data. Contract for T-011 (SSE UI consumer):
 * one event per proposal, {@code text} is the full proposal text. {@code candidateId} is
 * the persisted {@code JokeCandidate} id — present when the write succeeded, {@code null}
 * on degraded path. {@code resultId} is the persisted {@code generation_result} id —
 * present when the occurrence write succeeded, {@code null} when it failed or for
 * historical generations that pre-date T-094.
 *
 * <p>AI composite score is intentionally absent: it is revealed only after the owner
 * submits a rating (POST .../rating), not at proposal time.
 */
public record AlternateEndingProposalEvent(String text, Long candidateId, String resultId) {}
