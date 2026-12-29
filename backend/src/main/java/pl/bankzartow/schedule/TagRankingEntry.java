package pl.bankzartow.schedule;

public record TagRankingEntry(
        String tag,
        long totalShares,
        long totalReach,
        double viralityScore) {
}
