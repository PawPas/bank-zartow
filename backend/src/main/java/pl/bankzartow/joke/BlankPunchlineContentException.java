package pl.bankzartow.joke;

/** Thrown when a punchline's content is blank after normalization. Maps to 400. */
class BlankPunchlineContentException extends RuntimeException {

    BlankPunchlineContentException() {
        super("punchline content is blank after normalization");
    }
}
