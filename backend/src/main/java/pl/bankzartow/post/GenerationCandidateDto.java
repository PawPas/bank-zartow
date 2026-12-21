package pl.bankzartow.post;

record GenerationCandidateDto(
    String text,
    String mechanism,
    String status,
    String rejectionStage,
    String rejectionReason,
    Double aiScore,
    Integer rankerScore,
    Integer rankerPosition
) {}
