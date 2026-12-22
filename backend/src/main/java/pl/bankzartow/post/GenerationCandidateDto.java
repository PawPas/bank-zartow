package pl.bankzartow.post;

record GenerationCandidateDto(
    long id,
    String text,
    String mechanism,
    String status,
    String rejectionStage,
    String rejectionReason,
    Double aiScore,
    Integer rankerScore,
    Integer rankerPosition,
    Integer userScore
) {}
