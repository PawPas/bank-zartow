package pl.bankzartow.post;

record CandidateInput(
        String generationId,
        String punchline,
        String technique,
        String provider,
        String model,
        String promptVersion) {}
