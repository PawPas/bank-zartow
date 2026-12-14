package pl.bankzartow.arena;

/**
 * The three comparison outcomes that trigger an Elo rating update.
 *
 * <p>BOTH_UNFUNNY and SKIPPED are intentionally absent: those outcomes are
 * handled by the voting service in T-042 (negative_count increment / no-op)
 * and must never be passed to {@link EloRating#update}.
 */
public enum EloVote {
    A_WINS,
    B_WINS,
    EQUALLY_FUNNY
}
