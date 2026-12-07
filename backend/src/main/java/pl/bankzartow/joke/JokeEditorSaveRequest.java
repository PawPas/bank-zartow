package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/jokes/{id}/editor}. Both fields are required (non-null);
 * an empty {@code ending} means no split. The blank-intro check lives in
 * {@link JokeService}. {@code version} guards against concurrent edits (409).
 */
public record JokeEditorSaveRequest(
        @NotNull(message = "Wstęp żartu jest wymagany.")
        @Size(max = 2000, message = "Wstęp może mieć najwyżej 2000 znaków.")
        String intro,
        @NotNull(message = "Oryginalna puenta jest wymagana.")
        @Size(max = 2000, message = "Oryginalna puenta może mieć najwyżej 2000 znaków.")
        String ending,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
