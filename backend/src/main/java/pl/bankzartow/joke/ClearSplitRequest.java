package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;

/** Body of {@code DELETE /api/jokes/{id}/split}. */
public record ClearSplitRequest(
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
