package pl.bankzartow.arena;

class UnsupportedArenaModeException extends RuntimeException {

    UnsupportedArenaModeException(ArenaMode mode) {
        super("Arena mode not supported in MVP: " + mode);
    }
}
