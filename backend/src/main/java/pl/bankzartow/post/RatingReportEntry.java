package pl.bankzartow.post;

import java.time.Instant;

public record RatingReportEntry(
        long candidateId,
        String resultId,
        int userScore,
        Double aiScore,
        Instant createdAt,
        Instant updatedAt,
        String generationId,
        Integer position,
        String mode,
        String criticModel,
        String criticPromptVersion,
        FirstEntry first) {

    public record FirstEntry(
            String resultId,
            int userScore,
            Double aiScore,
            String generationId,
            Integer position,
            String mode,
            String criticModel,
            String criticPromptVersion) {}
}
