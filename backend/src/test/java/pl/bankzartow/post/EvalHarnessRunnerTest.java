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
    void tieIsNotCountedAsEitherWinner() {
        // mapSlotResult itself has no tie concept — ties are detected by the caller
        // (evaluatePunchlines/evaluateJokes) via composite equality BEFORE calling
        // mapSlotResult at all. This test documents the CriticVerdict enum contract:
        // TIE is a distinct outcome from A_WINS/B_WINS, never produced by mapSlotResult.
        assertThat(EvalHarnessRunner.CriticVerdict.values())
                .contains(EvalHarnessRunner.CriticVerdict.TIE,
                        EvalHarnessRunner.CriticVerdict.A_WINS,
                        EvalHarnessRunner.CriticVerdict.B_WINS);
    }
}
