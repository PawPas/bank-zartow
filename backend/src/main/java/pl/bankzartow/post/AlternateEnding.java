package pl.bankzartow.post;

import java.util.Objects;

/**
 * A single alternate ending (punchline) proposal produced by an
 * {@link AlternateEndingsGenerator}. The value is provider-neutral: it carries
 * only the proposal text and the AI composite score (null when Critic is disabled
 * or the pipeline runs in mock mode).
 */
public record AlternateEnding(String text, Double compositeScore) {

    public AlternateEnding(String text) {
        this(text, null);
    }

    public AlternateEnding {
        Objects.requireNonNull(text, "text");
    }
}
