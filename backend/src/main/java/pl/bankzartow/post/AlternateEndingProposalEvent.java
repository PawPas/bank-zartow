package pl.bankzartow.post;

/**
 * SSE event data for a single alternate-ending proposal.
 *
 * <p>Sent as {@code event: proposal} with JSON data. Contract for T-011 (SSE UI consumer):
 * one event per proposal, {@code text} is the full proposal text. {@code candidateId} is
 * the persisted {@code JokeCandidate} id — present when the write succeeded, {@code null}
 * on degraded path (write failed; existing frontend ignores this field).
 */
public record AlternateEndingProposalEvent(String text, Long candidateId) {}
