package pl.bankzartow.post;

import java.util.Objects;

/**
 * A single alternate ending (punchline) proposal produced by an
 * {@link AlternateEndingsGenerator}. The value is provider-neutral: it carries
 * only the proposal text and the AI composite score (null when Critic is disabled
 * or the pipeline runs in mock mode).
 */
public record AlternateEnding(String text, Double compositeScore, Integer rankerScore, Integer rankerPosition) {

    public AlternateEnding(String text) {
        this(text, null, null, null);
    }

    public AlternateEnding(String text, Double compositeScore) {
        this(text, compositeScore, null, null);
    }

    public AlternateEnding {
        Objects.requireNonNull(text, "text");
    }
}
