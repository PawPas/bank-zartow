package pl.bankzartow.joke;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Body of {@code POST /api/jokes/{id}/punchlines/bulk}. {@code version} is the
 * optimistic-lock version of the joke the client last saw — a mismatch returns
 * 409 so concurrent edits never overwrite each other silently.
 */
public record BulkAddPunchlinesRequest(
        @NotNull(message = "Lista treści jest wymagana.")
        List<String> contents,
        @NotNull(message = "Wersja żartu jest wymagana.")
        Long version) {
}
