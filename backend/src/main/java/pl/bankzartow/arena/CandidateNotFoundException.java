package pl.bankzartow.arena;

public class CandidateNotFoundException extends RuntimeException {

    public CandidateNotFoundException(Long candidateId) {
        super("Candidate not found: " + candidateId);
    }
}
