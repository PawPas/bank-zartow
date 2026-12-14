package pl.bankzartow.arena;

public enum ComparisonResult {
    A_WINS,
    B_WINS,
    EQUALLY_FUNNY,
    /** Owner found neither candidate funny. Updates negative_count in T-042; Elo is not adjusted. */
    BOTH_UNFUNNY,
    /** Owner skipped without voting. No Elo update, no negative_count. */
    SKIPPED
}
