package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Feature-flags for the JokeOrchestrator pipeline roles.
 *
 * <p>All three roles are enabled by default; flags exist so individual roles can be
 * disabled via configuration for testing and cost control — without changing code.
 *
 * <p>Writer cannot be disabled: without it there are no proposals to review.
 * Disabling Critic also implicitly skips Doctor (no REVISE items without Critic).
 *
 * <p>Separated from {@link AlternateEndingsProperties} intentionally: that record
 * governs tunable limits and timeouts; this record governs role selection. Mixing
 * them would blur the responsibility boundary and make both records harder to
 * document and test.
 */
@ConfigurationProperties(prefix = "app.post.pipeline")
public record PipelineProperties(
        @DefaultValue("true") boolean analyzerEnabled,
        @DefaultValue("true") boolean criticEnabled,
        @DefaultValue("true") boolean doctorEnabled,
        @DefaultValue("classic") String mode,
        @DefaultValue("1") int maxPerMechanism,
        @DefaultValue("2") int maxPerFirstWord,
        @DefaultValue("true") boolean rankerEnabled,
        @DefaultValue("10") int rankerTopSize,
        @DefaultValue("48") int rankerPoolSize) {

    public PipelineProperties {
        if (maxPerMechanism <= 0) {
            throw new IllegalArgumentException(
                    "app.post.pipeline.max-per-mechanism must be positive, was " + maxPerMechanism);
        }
        if (maxPerFirstWord <= 0) {
            throw new IllegalArgumentException(
                    "app.post.pipeline.max-per-first-word must be positive, was " + maxPerFirstWord);
        }
        if (rankerTopSize <= 0) {
            throw new IllegalArgumentException(
                    "app.post.pipeline.ranker-top-size must be positive, was " + rankerTopSize);
        }
        if (rankerPoolSize <= 0) {
            throw new IllegalArgumentException(
                    "app.post.pipeline.ranker-pool-size must be positive, was " + rankerPoolSize);
        }
    }
}
