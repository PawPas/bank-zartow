package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/jokes/{id}/punchlines/{pid}/select}. {@code version}
 * is the joke's current optimistic-lock version — a mismatch returns 409.
 */
public record SelectPunchlineRequest(
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
