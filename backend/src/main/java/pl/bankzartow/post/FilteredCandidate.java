package pl.bankzartow.post;

record FilteredCandidate(GenerationCandidate candidate, String rejectionReason) {

    boolean accepted() {
        return rejectionReason == null;
    }
}
