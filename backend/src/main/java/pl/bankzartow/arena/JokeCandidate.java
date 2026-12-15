package pl.bankzartow.arena;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Immutable snapshot of the setup+punchline pair submitted to Arena for evaluation.
 * The content fields are never modified after creation; only {@code status} and
 * {@code visibility} may change as the candidate moves through the arena lifecycle.
 *
 * <p>{@code source_joke_id} is a loose back-reference to the joke bank — no FK
 * constraint is enforced at the database level so that arena rows survive bank
 * deletions without cascades (see V6__create_joke_candidate.sql).
 *
 * <p>{@code content_hash} is computed by the write service (trim + lowercase +
 * collapse spaces on {@code setup + U+001F + punchline}, see
 * {@code CandidateWriteService} for the exact separator rationale — U+0000 is
 * rejected by PostgreSQL UTF-8 text columns) and stored here for deduplication;
 * not computed by the entity itself.
 */
@Entity
@Table(name = "joke_candidate")
public class JokeCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "source_joke_id", updatable = false)
    private Long sourceJokeId;

    @Column(name = "setup_group_id", nullable = false, updatable = false)
    private String setupGroupId;

    @Column(nullable = false, updatable = false)
    private String setup;

    @Column(nullable = false, updatable = false)
    private String punchline;

    @Column(nullable = false, updatable = false)
    private String language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CandidateOrigin origin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CandidateVisibility visibility;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CandidateStatus status;

    @Column(name = "generation_id", updatable = false)
    private String generationId;

    @Column(updatable = false)
    private String model;

    @Column(name = "prompt_version", updatable = false)
    private String promptVersion;

    @Column(name = "content_hash")
    private String contentHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JokeCandidate() {
    }

    public JokeCandidate(
            String ownerUserId,
            Long sourceJokeId,
            String setupGroupId,
            String setup,
            String punchline,
            String language,
            CandidateOrigin origin,
            CandidateVisibility visibility,
            CandidateStatus status,
            String generationId,
            String model,
            String promptVersion,
            String contentHash,
            Instant createdAt) {
        this.ownerUserId = ownerUserId;
        this.sourceJokeId = sourceJokeId;
        this.setupGroupId = setupGroupId;
        this.setup = setup;
        this.punchline = punchline;
        this.language = language;
        this.origin = origin;
        this.visibility = visibility;
        this.status = status;
        this.generationId = generationId;
        this.model = model;
        this.promptVersion = promptVersion;
        this.contentHash = contentHash;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public Long getSourceJokeId() {
        return sourceJokeId;
    }

    public String getSetupGroupId() {
        return setupGroupId;
    }

    public String getSetup() {
        return setup;
    }

    public String getPunchline() {
        return punchline;
    }

    public String getLanguage() {
        return language;
    }

    public CandidateOrigin getOrigin() {
        return origin;
    }

    public CandidateVisibility getVisibility() {
        return visibility;
    }

    public CandidateStatus getStatus() {
        return status;
    }

    public String getGenerationId() {
        return generationId;
    }

    public String getModel() {
        return model;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public String getContentHash() {
        return contentHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Marks this candidate as saved to the bank. */
    void promote() {
        this.status = CandidateStatus.PROMOTED;
    }
}
