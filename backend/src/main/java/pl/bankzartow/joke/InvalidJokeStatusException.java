package pl.bankzartow.joke;

/**
 * Thrown when a request carries a status value not in the allowed set
 * ({@code pomysl}, {@code do_poprawy}, {@code gotowy}, {@code opublikowany}).
 * Mapped to 400 by {@link JokeExceptionHandler}.
 */
class InvalidJokeStatusException extends RuntimeException {

    InvalidJokeStatusException(String status) {
        super("Unknown joke status: " + status);
    }
}
