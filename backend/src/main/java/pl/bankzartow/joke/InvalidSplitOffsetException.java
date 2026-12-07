package pl.bankzartow.joke;

class InvalidSplitOffsetException extends RuntimeException {

    InvalidSplitOffsetException(int offset, int contentCodePoints) {
        super("punchlineStart " + offset + " must be >= 1 and < " + contentCodePoints);
    }
}
