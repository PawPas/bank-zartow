package pl.bankzartow.joke;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code PATCH /api/jokes/{id}/status}. Carries the desired status value
 * and the optimistic-lock version the client last saw — a mismatch makes the
 * update fail with 409 instead of silently overwriting a concurrent change.
 */
public record JokeStatusUpdateRequest(
        @NotBlank(message = "Status żartu jest wymagany.")
        String status,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
