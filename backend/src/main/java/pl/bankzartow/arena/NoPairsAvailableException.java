package pl.bankzartow.arena;

class NoPairsAvailableException extends RuntimeException {

    NoPairsAvailableException() {
        super("No candidate pairs available for this user");
    }
}
