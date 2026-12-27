package pl.bankzartow.joke;

import java.util.List;

/** Paginated list response for {@code GET /api/jokes/{id}/versions}. */
record JokeVersionPageResponse(List<JokeVersionSummary> items, int page, int size, long totalElements) {}
