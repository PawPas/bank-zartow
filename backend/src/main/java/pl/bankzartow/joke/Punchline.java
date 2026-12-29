package pl.bankzartow.joke;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * An alternate punchline for a joke. The original joke content (in {@code joke.content})
 * is never replaced; punchlines are additions only. At most one punchline per joke may
 * have {@code selected = true} — enforced by a partial unique index in V4__punchline.sql.
 */
@Entity
@Table(name = "punchline")
public class Punchline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "joke_id", nullable = false, updatable = false)
    private Long jokeId;

    @Column(nullable = false)
    private String content;

    @Column(nullable = false)
    private boolean selected;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(nullable = false)
    private String origin;

    @Column(name = "source_candidate_id")
    private Long sourceCandidateId;

    protected Punchline() {
    }

    Punchline(Long jokeId, String content, boolean selected, Instant createdAt) {
        this(jokeId, content, selected, createdAt, "USER", null);
    }

    Punchline(Long jokeId, String content, boolean selected, Instant createdAt,
              String origin, Long sourceCandidateId) {
        this.jokeId = jokeId;
        this.content = content;
        this.selected = selected;
        this.createdAt = createdAt;
        this.origin = origin;
        this.sourceCandidateId = sourceCandidateId;
    }

    void setSelected(boolean selected) {
        this.selected = selected;
    }

    public Long getId() {
        return id;
    }

    public Long getJokeId() {
        return jokeId;
    }

    public String getContent() {
        return content;
    }

    public boolean isSelected() {
        return selected;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Long getVersion() {
        return version;
    }

    public String getOrigin() {
        return origin;
    }

    public Long getSourceCandidateId() {
        return sourceCandidateId;
    }
}
