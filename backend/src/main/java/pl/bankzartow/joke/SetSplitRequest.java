package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code PATCH /api/jokes/{id}/split}. {@code version} guards against
 * concurrent edits; {@code punchlineStart} is in Unicode code points (D-27-3).
 */
public record SetSplitRequest(
        @NotNull(message = "Pozycja podziału jest wymagana.")
        Integer punchlineStart,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
