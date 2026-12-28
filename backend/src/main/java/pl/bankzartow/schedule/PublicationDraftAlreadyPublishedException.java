package pl.bankzartow.schedule;

class PublicationDraftAlreadyPublishedException extends RuntimeException {

    PublicationDraftAlreadyPublishedException(long draftId) {
        super("publication draft " + draftId + " is already published");
    }
}
