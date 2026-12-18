package pl.bankzartow.post;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tunables for the alternate-endings core. All values have safe defaults so the
 * feature works with no configuration and no secrets. The mock settings
 * ({@code mockCount}, {@code mockInterval}) describe the default source; the
 * limit settings ({@code maxCount}, {@code maxLength}, {@code timeout}) are the
 * provider-neutral rules enforced by {@link AlternateEndingsService}.
 *
 * <p>{@code timeout} is the per-generation deadline applied inside the generation
 * pipeline (LLM calls). {@code jobTimeout} is the hard outer deadline for the whole
 * background job; it must be {@code >= timeout} so the pipeline can always fire first.
 */
@ConfigurationProperties(prefix = "app.post.alternate-endings")
public record AlternateEndingsProperties(
        @DefaultValue("5") int maxCount,
        @DefaultValue("280") int maxLength,
        @DefaultValue("225s") Duration timeout,
        @DefaultValue("240s") Duration jobTimeout,
        @DefaultValue("3") int mockCount,
        @DefaultValue("150ms") Duration mockInterval,
        @DefaultValue("10s") Duration heartbeatInterval) {

    public AlternateEndingsProperties {
        requirePositive(maxCount, "max-count");
        requirePositive(maxLength, "max-length");
        requirePositive(mockCount, "mock-count");
        requirePositiveDuration(timeout, "timeout");
        requirePositiveDuration(jobTimeout, "job-timeout");
        requireNonNegativeDuration(mockInterval, "mock-interval");
        requirePositiveDuration(heartbeatInterval, "heartbeat-interval");
        if (jobTimeout.compareTo(timeout) < 0) {
            throw new IllegalArgumentException(
                    "app.post.alternate-endings.job-timeout (" + jobTimeout
                            + ") must be >= timeout (" + timeout + ")");
        }
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(
                    "app.post.alternate-endings." + name + " must be positive, was " + value);
        }
    }

    private static void requirePositiveDuration(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(
                    "app.post.alternate-endings." + name + " must be a positive duration, was " + value);
        }
    }

    private static void requireNonNegativeDuration(Duration value, String name) {
        if (value == null || value.isNegative()) {
            throw new IllegalArgumentException(
                    "app.post.alternate-endings." + name + " must not be negative, was " + value);
        }
    }
}
