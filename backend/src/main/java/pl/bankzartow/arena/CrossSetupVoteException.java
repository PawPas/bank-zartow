package pl.bankzartow.arena;

class CrossSetupVoteException extends RuntimeException {

    CrossSetupVoteException() {
        super("ARENA_PUNCHLINES vote candidates must share the same non-null setupGroupId");
    }
}
