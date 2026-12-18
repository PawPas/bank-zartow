package pl.bankzartow.arena;

class IdenticalPunchlinesException extends RuntimeException {

    IdenticalPunchlinesException() {
        super("Both candidates have identical punchline text");
    }
}
