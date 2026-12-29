package pl.bankzartow.joke;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Immutable snapshot of a joke's content before a punchline selection (T-123).
 * Stored with the joke's state at the time of snapshot; the current state lives
 * in {@link Joke}. The {@code jokeId} is a plain {@code Long} — no JPA relation.
 */
@Entity
@Table(name = "joke_version")
public class JokeVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "joke_id", nullable = false, updatable = false)
    private Long jokeId;

    @Column(nullable = false, updatable = false)
    private String content;

    @Column(name = "punchline_start", updatable = false)
    private Integer punchlineStart;

    @Column(nullable = false, updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JokeVersion() {
    }

    JokeVersion(Long jokeId, String content, Integer punchlineStart, String reason, Instant createdAt) {
        this.jokeId = jokeId;
        this.content = content;
        this.punchlineStart = punchlineStart;
        this.reason = reason;
        this.createdAt = createdAt;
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

    public Integer getPunchlineStart() {
        return punchlineStart;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
