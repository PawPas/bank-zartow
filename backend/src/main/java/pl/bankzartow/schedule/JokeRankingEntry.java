package pl.bankzartow.schedule;

public record JokeRankingEntry(
        long jokeId,
        long snapshotId,
        long publicationDraftId,
        int reach,
        int shares,
        double viralityScore) {
}
