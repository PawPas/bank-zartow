package pl.bankzartow.schedule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Record of exactly what was published to Instagram (T-145, Epik 3/C5) and,
 * optionally, the manually-entered measurement results (T-146, Epik 3/C6).
 * The publish-time fields (content snapshot, link, timestamps) are immutable after
 * creation ({@code updatable = false}). The metric fields (reach, shares, saves,
 * measuredAt) are mutable and updated via {@link #updateMetrics}.
 *
 * <p>{@code publicationDraftId} is a loose back-reference without an FK constraint,
 * following the same pattern as {@code joke_id} in {@code publication_draft}.
 *
 * <p>{@code mechanism} is always {@code UNKNOWN} in this release. A future task will
 * introduce per-joke origin tracking; until then all entries carry {@code UNKNOWN}
 * per domain convention ("starsze wpisy bez danych o pochodzeniu oznaczyć jako nieznane").
 */
@Entity
@Table(name = "published_snapshot")
class PublishedSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "publication_draft_id", nullable = false, updatable = false)
    private Long publicationDraftId;

    @Column(name = "published_at", nullable = false, updatable = false)
    private Instant publishedAt;

    @Column(nullable = false, updatable = false)
    private String link;

    @Column(name = "slide_text_snapshot", nullable = false, updatable = false)
    private String slideTextSnapshot;

    @Column(name = "caption_snapshot", updatable = false)
    private String captionSnapshot;

    @Column(name = "template_snapshot", nullable = false, updatable = false)
    private String templateSnapshot;

    @Column(name = "tags_snapshot", updatable = false)
    private String tagsSnapshot;

    @Column(nullable = false, updatable = false)
    private String mechanism;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "measured_at")
    private Instant measuredAt;

    @Column
    private Integer reach;

    @Column
    private Integer shares;

    @Column
    private Integer saves;

    protected PublishedSnapshot() {
    }

    PublishedSnapshot(Long publicationDraftId, Instant publishedAt, String link,
                      String slideTextSnapshot, String captionSnapshot,
                      String templateSnapshot, String tagsSnapshot, Instant createdAt) {
        this.publicationDraftId = publicationDraftId;
        this.publishedAt = publishedAt;
        this.link = link;
        this.slideTextSnapshot = slideTextSnapshot;
        this.captionSnapshot = captionSnapshot;
        this.templateSnapshot = templateSnapshot;
        this.tagsSnapshot = tagsSnapshot;
        this.mechanism = "UNKNOWN";
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getPublicationDraftId() {
        return publicationDraftId;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public String getLink() {
        return link;
    }

    public String getSlideTextSnapshot() {
        return slideTextSnapshot;
    }

    public String getCaptionSnapshot() {
        return captionSnapshot;
    }

    public String getTemplateSnapshot() {
        return templateSnapshot;
    }

    public String getTagsSnapshot() {
        return tagsSnapshot;
    }

    public String getMechanism() {
        return mechanism;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getMeasuredAt() {
        return measuredAt;
    }

    public Integer getReach() {
        return reach;
    }

    public Integer getShares() {
        return shares;
    }

    public Integer getSaves() {
        return saves;
    }

    void updateMetrics(Instant measuredAt, Integer reach, Integer shares, Integer saves) {
        this.measuredAt = measuredAt;
        this.reach = reach;
        this.shares = shares;
        this.saves = saves;
    }
}
