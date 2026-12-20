package pl.bankzartow.post;

class InvalidRatingScoreException extends RuntimeException {

    InvalidRatingScoreException(int score) {
        super("Rating score must be between 1 and 5, was: " + score);
    }
}
