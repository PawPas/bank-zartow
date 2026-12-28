package pl.bankzartow.schedule;

import jakarta.validation.constraints.NotNull;

public record CreatePublicationDraftRequest(
        @NotNull DraftTemplate template,
        String caption) {
}
