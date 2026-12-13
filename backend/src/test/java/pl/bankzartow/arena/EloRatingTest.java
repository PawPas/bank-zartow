package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for EloRating (task T-041). No Spring context, no database.
 */
class EloRatingTest {

    private static final double K = 32.0;
    private static final double TOLERANCE = 0.5;

    @Test
    void symmetricMatchAWinsGives1516And1484() {
        // Brief §5.1 reference example: 1500 vs 1500, A wins, K=32 → A=1516, B=1484
        EloRating.Result result = EloRating.update(1500, 1500, EloVote.A_WINS, K);

        assertThat(result.newRatingA()).isCloseTo(1516.0, within(TOLERANCE));
        assertThat(result.newRatingB()).isCloseTo(1484.0, within(TOLERANCE));
    }

    @Test
    void symmetricMatchBWinsGives1484And1516() {
        EloRating.Result result = EloRating.update(1500, 1500, EloVote.B_WINS, K);

        assertThat(result.newRatingA()).isCloseTo(1484.0, within(TOLERANCE));
        assertThat(result.newRatingB()).isCloseTo(1516.0, within(TOLERANCE));
    }

    @Test
    void symmetricMatchDrawLeavesRatingsUnchanged() {
        EloRating.Result result = EloRating.update(1500, 1500, EloVote.EQUALLY_FUNNY, K);

        assertThat(result.newRatingA()).isCloseTo(1500.0, within(TOLERANCE));
        assertThat(result.newRatingB()).isCloseTo(1500.0, within(TOLERANCE));
    }

    @Test
    void weakerPlayerWinningGainsMuchMoreThanEqualsWouldGain() {
        // A=1400 (weaker) beats B=1600 (stronger).
        // E_A = 1/(1+10^(200/400)) ≈ 0.24 → gain = 32*(1-0.24) ≈ +24 points
        // If both were equal the gain would be only +16 points.
        EloRating.Result result = EloRating.update(1400, 1600, EloVote.A_WINS, K);

        assertThat(result.newRatingA()).isGreaterThan(1416.0);
        assertThat(result.newRatingB()).isLessThan(1584.0);
        // Sum of ratings is conserved
        assertThat(result.newRatingA() + result.newRatingB()).isCloseTo(3000.0, within(0.001));
    }

    @Test
    void strongerPlayerWinningGainsLessThanEqualsWouldGain() {
        // A=1600 (stronger) beats B=1400 (weaker).
        // Expected gain for A is small (< 16 points).
        EloRating.Result result = EloRating.update(1600, 1400, EloVote.A_WINS, K);

        assertThat(result.newRatingA()).isLessThan(1616.0);
        assertThat(result.newRatingA()).isGreaterThan(1600.0);
        assertThat(result.newRatingA() + result.newRatingB()).isCloseTo(3000.0, within(0.001));
    }

    @Test
    void drawWithUnequalRatingsMovesStrongerPlayerDown() {
        // A=1600 draws with B=1400 — A was expected to win, so draw hurts A.
        EloRating.Result result = EloRating.update(1600, 1400, EloVote.EQUALLY_FUNNY, K);

        assertThat(result.newRatingA()).isLessThan(1600.0);
        assertThat(result.newRatingB()).isGreaterThan(1400.0);
        assertThat(result.newRatingA() + result.newRatingB()).isCloseTo(3000.0, within(0.001));
    }

    @Test
    void ratingsSumIsAlwaysConserved() {
        // The Elo formula is zero-sum: gain by one equals loss by the other.
        double sumBefore = 1523.0 + 1477.0;

        assertThat(EloRating.update(1523, 1477, EloVote.A_WINS, K).newRatingA()
                + EloRating.update(1523, 1477, EloVote.A_WINS, K).newRatingB())
                .isCloseTo(sumBefore, within(0.001));

        assertThat(EloRating.update(1523, 1477, EloVote.EQUALLY_FUNNY, K).newRatingA()
                + EloRating.update(1523, 1477, EloVote.EQUALLY_FUNNY, K).newRatingB())
                .isCloseTo(sumBefore, within(0.001));
    }

    @Test
    void customKFactorScalesTheUpdate() {
        // K=64 should double the delta compared to K=32.
        EloRating.Result k32 = EloRating.update(1500, 1500, EloVote.A_WINS, 32);
        EloRating.Result k64 = EloRating.update(1500, 1500, EloVote.A_WINS, 64);

        double deltaK32 = k32.newRatingA() - 1500;
        double deltaK64 = k64.newRatingA() - 1500;
        assertThat(deltaK64).isCloseTo(deltaK32 * 2, within(0.001));
    }
}
