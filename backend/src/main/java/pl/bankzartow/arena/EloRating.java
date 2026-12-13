package pl.bankzartow.arena;

/**
 * Pure, stateless Elo rating calculation (epic E-AR, task T-041).
 *
 * <p>Formula (§5.1 of the brief):
 * <pre>
 *   E_A = 1 / (1 + 10^((R_B - R_A) / 400))
 *   E_B = 1 - E_A
 *   new_R_A = R_A + K * (S_A - E_A)
 *   new_R_B = R_B + K * (S_B - E_B)
 * </pre>
 * Score assignments: A_WINS → S_A=1, S_B=0; B_WINS → S_A=0, S_B=1;
 * EQUALLY_FUNNY → S_A=S_B=0.5.
 *
 * <p>BOTH_UNFUNNY and SKIPPED are intentionally not handled here — those
 * outcomes are routed by the voting service (T-042) to a negative_count
 * increment or a no-op respectively, without invoking this function.
 *
 * <p>Returned values are unrounded ({@code double}). Round only at the UI
 * boundary (§5.3).
 */
public final class EloRating {

    /** Default initial Elo score for a candidate with no prior comparisons. §5.1 */
    public static final double DEFAULT_INITIAL_RATING = 1500.0;

    private EloRating() {
    }

    public record Result(double newRatingA, double newRatingB) {
    }

    /**
     * Computes new Elo ratings after one comparison.
     *
     * @param ratingA   current Elo of candidate A
     * @param ratingB   current Elo of candidate B
     * @param vote      outcome of the comparison (A_WINS / B_WINS / EQUALLY_FUNNY)
     * @param kFactor   sensitivity factor; pass 32 for the standard arena setting
     * @return new ratings for A and B; values are unrounded
     */
    public static Result update(double ratingA, double ratingB, EloVote vote, double kFactor) {
        double eA = 1.0 / (1.0 + Math.pow(10.0, (ratingB - ratingA) / 400.0));
        double eB = 1.0 - eA;

        double sA = switch (vote) {
            case A_WINS -> 1.0;
            case B_WINS -> 0.0;
            case EQUALLY_FUNNY -> 0.5;
        };
        double sB = 1.0 - sA;

        return new Result(ratingA + kFactor * (sA - eA), ratingB + kFactor * (sB - eB));
    }
}
