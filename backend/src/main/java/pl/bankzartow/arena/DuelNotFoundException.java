package pl.bankzartow.arena;

import java.util.UUID;

class DuelNotFoundException extends RuntimeException {

    DuelNotFoundException(UUID duelId) {
        super("Duel not found: " + duelId);
    }
}
