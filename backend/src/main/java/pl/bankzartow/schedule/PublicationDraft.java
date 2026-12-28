package pl.bankzartow.schedule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/**
 * An independent, editable copy of a joke's slide text, caption and layout
 * template, created from the joke's current content at the time of drafting
 * (T-141, Epik 2/C1).
 *
 * <p>{@code jokeId} and {@code sourceJokeVersionId} are loose back-references
 * stored without FK constraints so that publication drafts survive source joke
 * deletions without cascades — the same pattern as {@code source_joke_id} in
 * {@code joke_candidate} (see V6__create_joke_candidate.sql).
 *
 * <p>Known gap: when the source joke is deleted ({@code JokeDeletedEvent} from
 * T-127), this draft is NOT automatically removed — {@code jokeId} would then
 * point to a non-existent joke. Whether to cascade-delete or orphan publication
 * drafts on joke deletion is a separate owner decision (similar to D-W-3),
 * deferred to a future task. DO NOT add a {@code JokeDeletedEvent} listener
 * here without an explicit owner decision.
 */
@Entity
@Table(name = "publication_draft")
public class PublicationDraft {

    private static final String DRAFT = "DRAFT";
    private static final String PUBLISHED = "PUBLISHED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "joke_id", nullable = false, updatable = false)
    private Long jokeId;

    @Column(name = "source_joke_version_id", updatable = false)
    private Long sourceJokeVersionId;

    @Column(name = "slide_text", nullable = false)
    private String slideText;

    @Column
    private String caption;

    @Column(nullable = false)
    private String template;

    @Column(name = "selected_punchline_id", updatable = false)
    private Long selectedPunchlineId;

    @Column(nullable = false)
    private String status;

    @Column(name = "scheduled_date")
    private LocalDate scheduledDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PublicationDraft() {
    }

    PublicationDraft(Long jokeId, Long sourceJokeVersionId, String slideText, String caption,
                     String template, Long selectedPunchlineId, Instant now) {
        this.jokeId = jokeId;
        this.sourceJokeVersionId = sourceJokeVersionId;
        this.slideText = slideText;
        this.caption = caption;
        this.template = template;
        this.selectedPunchlineId = selectedPunchlineId;
        this.status = DRAFT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Applies partial updates. {@code null} means "do not change this field".
     * To clear {@code caption}, pass an empty string.
     */
    void patch(String slideText, String caption, String template, Instant now) {
        if (slideText != null) {
            this.slideText = slideText;
        }
        if (caption != null) {
            this.caption = caption;
        }
        if (template != null) {
            this.template = template;
        }
        this.updatedAt = now;
    }

    void setScheduledDate(LocalDate date) {
        this.scheduledDate = date;
    }

    void publish() {
        this.status = PUBLISHED;
    }

    boolean isDraft() {
        return DRAFT.equals(this.status);
    }

    public Long getId() {
        return id;
    }

    public Long getJokeId() {
        return jokeId;
    }

    public Long getSourceJokeVersionId() {
        return sourceJokeVersionId;
    }

    public String getSlideText() {
        return slideText;
    }

    public String getCaption() {
        return caption;
    }

    public String getTemplate() {
        return template;
    }

    public Long getSelectedPunchlineId() {
        return selectedPunchlineId;
    }

    public String getStatus() {
        return status;
    }

    public LocalDate getScheduledDate() {
        return scheduledDate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
