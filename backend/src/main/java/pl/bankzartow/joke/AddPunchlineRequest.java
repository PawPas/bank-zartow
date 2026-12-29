package pl.bankzartow.joke;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/jokes/{id}/punchlines}. {@code version} is the
 * optimistic-lock version of the joke the client last saw — a mismatch returns
 * 409 so concurrent edits never overwrite each other silently.
 * {@code candidateId} is optional: when present the server compares the submitted
 * content with the original generation candidate text to determine whether origin
 * is AI (unchanged) or AI_EDITED (modified before accepting).
 */
public record AddPunchlineRequest(
        @NotBlank(message = "Treść puenty jest wymagana.")
        @Size(max = 1000, message = "Treść puenty może mieć najwyżej 1000 znaków.")
        String content,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version,
        Long candidateId) {
}
