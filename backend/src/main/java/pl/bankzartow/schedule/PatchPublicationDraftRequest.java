package pl.bankzartow.schedule;

public record PatchPublicationDraftRequest(
        String slideText,
        String caption,
        DraftTemplate template) {
}
