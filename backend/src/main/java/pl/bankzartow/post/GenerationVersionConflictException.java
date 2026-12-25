package pl.bankzartow.post;

/**
 * Thrown when a start-generation request carries a {@code version} that no longer
 * matches the stored joke. Mapped to 409 by {@link AlternateEndingSseExceptionHandler}.
 * No generation job is created when this is thrown.
 */
class GenerationVersionConflictException extends RuntimeException {

    GenerationVersionConflictException(long jokeId, long expected, long actual) {
        super("joke " + jokeId + " is at version " + actual
                + ", start request expected version " + expected);
    }
}
