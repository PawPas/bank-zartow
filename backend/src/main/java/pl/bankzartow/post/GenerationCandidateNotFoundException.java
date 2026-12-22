package pl.bankzartow.post;

class GenerationCandidateNotFoundException extends RuntimeException {

    GenerationCandidateNotFoundException() {
        super("GenerationCandidate not found or access denied");
    }
}
