package pl.bankzartow.post;

/**
 * SSE event data for a single alternate-ending proposal.
 *
 * <p>Sent as {@code event: proposal} with JSON data. Contract for T-011 (SSE UI consumer):
 * one event per proposal, {@code text} is the full proposal text.
 */
public record AlternateEndingProposalEvent(String text) {}
