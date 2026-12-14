package pl.bankzartow.arena;

import java.math.BigDecimal;

public record RankingEntry(
        Long candidateId,
        String setup,
        String punchline,
        BigDecimal elo,
        int wins,
        int losses,
        int draws,
        int comparisonCount,
        int negativeCount,
        boolean provisional) {
}
