package pl.bankzartow.schedule;

import java.time.Instant;
import java.time.LocalDate;

public record PublicationDraftResponse(
        Long id,
        Long jokeId,
        Long sourceJokeVersionId,
        String slideText,
        String caption,
        String template,
        Long selectedPunchlineId,
        String status,
        LocalDate scheduledDate,
        Instant createdAt,
        Instant updatedAt) {

    static PublicationDraftResponse from(PublicationDraft draft) {
        return new PublicationDraftResponse(
                draft.getId(),
                draft.getJokeId(),
                draft.getSourceJokeVersionId(),
                draft.getSlideText(),
                draft.getCaption(),
                draft.getTemplate(),
                draft.getSelectedPunchlineId(),
                draft.getStatus(),
                draft.getScheduledDate(),
                draft.getCreatedAt(),
                draft.getUpdatedAt());
    }
}
