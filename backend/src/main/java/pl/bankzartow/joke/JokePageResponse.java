package pl.bankzartow.joke;

import java.util.List;

/** Paginated list response for {@code GET /api/jokes}. */
public record JokePageResponse(List<JokeSummary> items, int page, int size, long totalElements) {}
