package pl.bankzartow.schedule;

class PublishedSnapshotNotFoundException extends RuntimeException {

    PublishedSnapshotNotFoundException(long publicationDraftId) {
        super("no published snapshot for publication draft " + publicationDraftId);
    }
}
