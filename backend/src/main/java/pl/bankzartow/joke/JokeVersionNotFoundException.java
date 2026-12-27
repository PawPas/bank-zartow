package pl.bankzartow.joke;

/** Thrown when the requested version does not exist or belongs to a different joke. Maps to 404. */
class JokeVersionNotFoundException extends RuntimeException {

    JokeVersionNotFoundException(long versionId) {
        super("joke version " + versionId + " not found");
    }
}
