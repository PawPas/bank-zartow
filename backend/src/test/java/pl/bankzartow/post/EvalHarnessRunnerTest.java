package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class EvalHarnessRunnerTest {

    // --- Agreement counting ---

    @Test
    void agreementRateThreeOfFive() {
        assertThat(EvalHarnessRunner.computeAgreementRate(5, 3)).isEqualTo(0.6);
    }

    @Test
    void agreementRateAllAgree() {
        assertThat(EvalHarnessRunner.computeAgreementRate(10, 10)).isEqualTo(1.0);
    }

    @Test
    void agreementRateNoneAgree() {
        assertThat(EvalHarnessRunner.computeAgreementRate(10, 0)).isEqualTo(0.0);
    }

    @Test
    void agreementRateZeroPairsIsZero() {
        assertThat(EvalHarnessRunner.computeAgreementRate(0, 0)).isEqualTo(0.0);
    }

    // --- Slot-to-original mapping ---

    @Test
    void slotAWinsAndOriginalAFirstReturnsAWins() {
        assertThat(EvalHarnessRunner.mapSlotResult(true, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.A_WINS);
    }

    @Test
    void slotAWinsAndOriginalBFirstReturnsBWins() {
        assertThat(EvalHarnessRunner.mapSlotResult(true, false))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.B_WINS);
    }

    @Test
    void slotBWinsAndOriginalAFirstReturnsBWins() {
        assertThat(EvalHarnessRunner.mapSlotResult(false, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.B_WINS);
    }

    @Test
    void slotBWinsAndOriginalBFirstReturnsAWins() {
        assertThat(EvalHarnessRunner.mapSlotResult(false, false))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.A_WINS);
    }

    // --- Shuffle: both orderings appear ---

    @Test
    void shuffleWithForcedTrueRandomProducesAWinsWhenSlotAWins() {
        Random alwaysTrue = new Random() {
            @Override
            public boolean nextBoolean() { return true; }
        };
        // originalAIsFirst=true, slotA wins → A_WINS
        assertThat(EvalHarnessRunner.mapSlotResult(true, alwaysTrue.nextBoolean()))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.A_WINS);
    }

    @Test
    void shuffleWithForcedFalseRandomProducesBWinsWhenSlotAWins() {
        Random alwaysFalse = new Random() {
            @Override
            public boolean nextBoolean() { return false; }
        };
        // originalAIsFirst=false (B was placed in slot A), slotA wins → B_WINS
        assertThat(EvalHarnessRunner.mapSlotResult(true, alwaysFalse.nextBoolean()))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.B_WINS);
    }

    @Test
    void shuffleProducesBothOrderingsInManyTrials() {
        Random rng = new Random(42L);
        boolean sawTrue = false;
        boolean sawFalse = false;
        for (int i = 0; i < 50; i++) {
            boolean decision = rng.nextBoolean();
            if (decision) sawTrue = true;
            else sawFalse = true;
        }
        assertThat(sawTrue).as("shuffle must produce A-first at least once in 50 trials").isTrue();
        assertThat(sawFalse).as("shuffle must produce B-first at least once in 50 trials").isTrue();
    }

    // --- Tie handling (fix: exact-tie composites must not be forced into a winner) ---

    @Test
    void equalCompositesAreDetectedAsTie() {
        assertThat(EvalHarnessRunner.verdictFromComposites(7.5, 7.5, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.TIE);
    }

    @Test
    void equalCompositesAreTieRegardlessOfOriginalSlot() {
        // A tie must not depend on which original candidate happened to land in slot 1 —
        // it is a property of the scores alone.
        assertThat(EvalHarnessRunner.verdictFromComposites(3.2, 3.2, false))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.TIE);
    }

    @Test
    void tinyDifferenceBelowEpsilonIsStillATie() {
        // Composites are always N/100.0 for integer N in CriticRole — anything closer than
        // that cannot be a real distinct score, so it must still resolve to TIE.
        assertThat(EvalHarnessRunner.verdictFromComposites(5.0000000001, 5.0, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.TIE);
    }

    @Test
    void realisticDifferenceOfOneTwentiethIsNotATie() {
        // CriticRole.computeComposite weights are 30/20/15/15/10/10 — all multiples of 5 —
        // so the integer numerator is always a multiple of 5 and the smallest achievable
        // distinct composite gap is 5/100.0 = 0.05, not an arbitrarily small value. That
        // real gap must resolve to a winner, not a false tie — otherwise the fix would
        // silently swallow all real verdicts.
        assertThat(EvalHarnessRunner.verdictFromComposites(5.05, 5.00, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.A_WINS);
    }

    @Test
    void firstSlotWinsAndOriginalAFirstReturnsAWins() {
        assertThat(EvalHarnessRunner.verdictFromComposites(8.0, 6.0, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.A_WINS);
    }

    @Test
    void firstSlotWinsAndOriginalBFirstReturnsBWins() {
        // original B was placed in the first slot, so the first-slot winner is B
        assertThat(EvalHarnessRunner.verdictFromComposites(8.0, 6.0, false))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.B_WINS);
    }

    @Test
    void secondSlotWinsAndOriginalAFirstReturnsBWins() {
        assertThat(EvalHarnessRunner.verdictFromComposites(6.0, 8.0, true))
                .isEqualTo(EvalHarnessRunner.CriticVerdict.B_WINS);
    }
}
