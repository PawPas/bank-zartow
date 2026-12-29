package pl.bankzartow.schedule;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;

record MetricsRequest(
        @NotNull Instant measuredAt,
        @PositiveOrZero Integer reach,
        @PositiveOrZero Integer shares,
        @PositiveOrZero Integer saves) {
}
