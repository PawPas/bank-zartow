package pl.bankzartow.arena;

/**
 * Single source of truth for Arena ranking scope identifiers.
 *
 * <p>Bug history: {@code VoteTransactor} computed {@code language + "-jokes-v1"} inline while
 * {@code ArenaController} defaulted the read-side {@code rankingScope} query param to the
 * unrelated literal {@code "PRIVATE_JOKES"}. The two strings never matched, so every vote wrote
 * a rating under a scope the ranking endpoint never queried — the ranking appeared permanently
 * empty despite successful votes. Centralizing the computation here removes the duplicated,
 * independently-maintained literals that caused the drift.
 */
final class RankingScopes {

    /** Suffix for the private, full-joke ranking scope (ARENA_JOKES, D-AR-2). */
    private static final String JOKES_SUFFIX = "-jokes-v1";

    private RankingScopes() {
    }

    /** The scope a vote on {@code language} candidates is recorded under and read back from. */
    static String jokesScope(String language) {
        return language + JOKES_SUFFIX;
    }

    /**
     * Default scope for {@code GET /api/arena/rankings/me} when the caller omits the
     * {@code rankingScope} query parameter. Fixed to {@code "pl"} per D-AR-3 (single-language
     * MVP) — matches {@link #jokesScope} for the only language the app writes today.
     */
    static final String DEFAULT_PRIVATE_JOKES_SCOPE = "pl-jokes-v1";
}
