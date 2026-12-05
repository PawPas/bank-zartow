package pl.bankzartow.post;

/**
 * SSE event data for a stream error. Sent as {@code event: error}.
 *
 * <p>Contract for T-011: {@code errorType} ∈ {@code "timeout"}, {@code "limitExceeded"},
 * {@code "proposalTooLong"}, {@code "sourceFailed"}, {@code "error"} (unexpected).
 * No silent completion: every error terminates the stream with this named event.
 */
public record AlternateEndingErrorEvent(String errorType, String message) {}
