package pl.bankzartow.joke;

/** Thrown when the requested punchline does not exist under the given joke. Maps to 404. */
class PunchlineNotFoundException extends RuntimeException {

    PunchlineNotFoundException(long punchlineId) {
        super("punchline " + punchlineId + " not found");
    }
}
