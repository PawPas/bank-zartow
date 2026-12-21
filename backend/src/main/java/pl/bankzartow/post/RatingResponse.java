package pl.bankzartow.post;

public record RatingResponse(long candidateId, String resultId, int userScore,
                              Double aiScore, Integer rankerScore, Integer rankerPosition) {}
