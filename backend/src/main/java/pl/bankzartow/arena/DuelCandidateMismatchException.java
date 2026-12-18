package pl.bankzartow.arena;

class DuelCandidateMismatchException extends RuntimeException {

    DuelCandidateMismatchException() {
        super("Vote candidates do not match the duel candidates");
    }
}
