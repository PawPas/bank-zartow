package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class AlternateEndingsPropertiesTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration JOB_TIMEOUT = Duration.ofSeconds(15);

    @Test
    void rejectsNonPositiveCountLimit() {
        assertThatThrownBy(() -> new AlternateEndingsProperties(
                0, 280, TIMEOUT, JOB_TIMEOUT, 3, Duration.ofMillis(150), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveTimeout() {
        assertThatThrownBy(() -> new AlternateEndingsProperties(
                5, 280, Duration.ZERO, JOB_TIMEOUT, 3, Duration.ofMillis(150), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveHeartbeatInterval() {
        assertThatThrownBy(() -> new AlternateEndingsProperties(
                5, 280, TIMEOUT, JOB_TIMEOUT, 3, Duration.ofMillis(150), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveJobTimeout() {
        assertThatThrownBy(() -> new AlternateEndingsProperties(
                5, 280, TIMEOUT, Duration.ZERO, 3, Duration.ofMillis(150), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsJobTimeoutSmallerThanTimeout() {
        assertThatThrownBy(() -> new AlternateEndingsProperties(
                5, 280, Duration.ofSeconds(20), Duration.ofSeconds(10),
                3, Duration.ofMillis(150), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("job-timeout");
    }

    @Test
    void acceptsJobTimeoutEqualToTimeout() {
        // Should not throw
        new AlternateEndingsProperties(
                5, 280, TIMEOUT, TIMEOUT, 3, Duration.ofMillis(150), Duration.ofSeconds(10));
    }
}
