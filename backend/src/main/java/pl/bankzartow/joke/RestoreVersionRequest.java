package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/jokes/{id}/versions/{versionId}/restore}. {@code version}
 * is the joke's current optimistic-lock version — a mismatch returns 409.
 */
record RestoreVersionRequest(
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
