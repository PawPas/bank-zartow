package pl.bankzartow.schedule;

class JokeNotReadyForPublicationException extends RuntimeException {

    JokeNotReadyForPublicationException(long jokeId, String actualStatus) {
        super("joke " + jokeId + " must be in status 'gotowy' to schedule, but was '" + actualStatus + "'");
    }
}
