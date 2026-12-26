package pl.bankzartow.joke;

/** Thrown when a tag name is blank after normalisation. Maps to 400. */
class BlankTagNameException extends RuntimeException {

    BlankTagNameException() {
        super("tag name is blank after normalisation");
    }
}
