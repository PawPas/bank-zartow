package pl.bankzartow.arena;

import java.util.Map;

/**
 * Report of blind config experiment results (T-061).
 *
 * <p>{@code winsPerLabel} and {@code winRatePerLabel} are computed only over
 * {@code totalDecided} comparisons (A_WINS or B_WINS). All other outcomes
 * (IDENTICAL, draws, "obie słabe", pending votes, skipped) are reported
 * separately and excluded from the denominator.
 */
public record ConfigExperimentReportDto(
        Map<String, Integer> winsPerLabel,
        int totalDecided,
        int totalIdentical,
        int totalPendingVote,
        int totalDraw,
        int totalBothUnfunny,
        int totalMissingResult,
        Map<String, Double> winRatePerLabel
) {
}
