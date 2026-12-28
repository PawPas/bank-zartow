package pl.bankzartow.schedule;

class PublicationDraftNotDeletableException extends RuntimeException {

    PublicationDraftNotDeletableException(long id, String status) {
        super("publication draft " + id + " cannot be deleted (status=" + status + ")");
    }
}
