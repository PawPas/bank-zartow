package pl.bankzartow.joke;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Set;

/**
 * A joke in the bank. {@code content} is the complete original joke (including its
 * own punchline); later tasks add status, tags and alternate punchlines without
 * ever overwriting this field (see {@code docs/EPIC-1.md}).
 *
 * <p>Timestamps are UTC {@link Instant}s (CONVENTIONS.md). {@code version} is an
 * optimistic-lock {@link Version} present from the first slice so every future
 * modifying operation can rely on it consistently.
 */
@Entity
@Table(name = "joke")
public class Joke {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "punchline_start")
    private Integer punchlineStart;

    @Column(nullable = false)
    private String status;

    private static final Set<String> VALID_STATUSES =
            Set.of("pomysl", "do_poprawy", "gotowy", "opublikowany");

    protected Joke() {
    }

    /**
     * Creates a new joke. {@code content} must already be normalized and non-blank;
     * validation lives in {@link JokeService}, not in the entity.
     */
    public Joke(String content, Instant createdAt) {
        this.content = content;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        this.status = "pomysl";
    }

    /**
     * Replaces the content and refreshes the modification timestamp.
     * [D-27-1] Always clears punchlineStart atomically: a stale offset after content
     * change is never valid, so it is removed without guessing.
     * {@code content} must already be normalized and non-blank (see {@link JokeService}).
     */
    void updateContent(String content, Instant now) {
        this.content = content;
        this.punchlineStart = null;
        this.updatedAt = now;
    }

    /** Sets or updates the split boundary (Unicode code-point offset). */
    void setPunchlineStart(int offset, Instant now) {
        this.punchlineStart = offset;
        this.updatedAt = now;
    }

    /** Removes the split boundary. */
    void clearPunchlineStart(Instant now) {
        this.punchlineStart = null;
        this.updatedAt = now;
    }

    /**
     * Atomically sets content and split boundary from the two-field editor
     * (T-028). No normalization is applied — the caller is responsible for
     * the exact bytes stored. {@code punchlineStart} may be null (no split).
     */
    void setEditorContent(String content, Integer punchlineStart, Instant now) {
        this.content = content;
        this.punchlineStart = punchlineStart;
        this.updatedAt = now;
    }

    /**
     * Marks the joke as modified at {@code now} without changing the content, so
     * Hibernate bumps the optimistic-lock version at flush. Used by punchline
     * operations that are treated as aggregate changes (docs/EPIC-1.md §8).
     */
    void touch(Instant now) {
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public Integer getPunchlineStart() {
        return punchlineStart;
    }

    public String getStatus() {
        return status;
    }

    /**
     * Changes the joke status. Only the four defined values are accepted;
     * any other value throws {@link InvalidJokeStatusException}.
     */
    void changeStatus(String newStatus) {
        if (!VALID_STATUSES.contains(newStatus)) {
            throw new InvalidJokeStatusException(newStatus);
        }
        this.status = newStatus;
    }
}
