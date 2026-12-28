package pl.bankzartow.schedule;

import java.time.Instant;

public record PublishedSnapshotResponse(
        Long id,
        Long publicationDraftId,
        Instant publishedAt,
        String link,
        String slideTextSnapshot,
        String captionSnapshot,
        String templateSnapshot,
        String tagsSnapshot,
        String mechanism,
        Instant createdAt) {

    static PublishedSnapshotResponse from(PublishedSnapshot snapshot) {
        return new PublishedSnapshotResponse(
                snapshot.getId(),
                snapshot.getPublicationDraftId(),
                snapshot.getPublishedAt(),
                snapshot.getLink(),
                snapshot.getSlideTextSnapshot(),
                snapshot.getCaptionSnapshot(),
                snapshot.getTemplateSnapshot(),
                snapshot.getTagsSnapshot(),
                snapshot.getMechanism(),
                snapshot.getCreatedAt());
    }
}
