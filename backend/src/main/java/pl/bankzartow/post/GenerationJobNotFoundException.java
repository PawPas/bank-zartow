package pl.bankzartow.post;

class GenerationJobNotFoundException extends RuntimeException {

    GenerationJobNotFoundException(String generationId) {
        super("Generation job not found: " + generationId);
    }
}
