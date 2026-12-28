package pl.bankzartow.schedule;

class PublicationDraftNotFoundException extends RuntimeException {

    PublicationDraftNotFoundException(long id) {
        super("publication draft " + id + " does not exist");
    }
}
