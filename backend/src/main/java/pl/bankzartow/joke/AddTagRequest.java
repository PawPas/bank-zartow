package pl.bankzartow.joke;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/jokes/{id}/tags}. {@code version} is the
 * optimistic-lock version of the joke the client last saw — a mismatch returns
 * 409 so concurrent edits never overwrite each other silently.
 */
record AddTagRequest(
        @NotBlank(message = "Nazwa tagu jest wymagana.")
        String name,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
