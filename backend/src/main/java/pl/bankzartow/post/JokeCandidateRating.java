package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Records the owner's rating of a joke candidate.
 * One row per (candidate_id, owner_user_id) pair.
 *
 * <p>first_result_id and first_user_score are set once on INSERT and never changed.
 * result_id and user_score are updated on each correction.
 *
 * <p>Both result references are logical (no FK to generation_result) and
 * candidate_id is a logical reference (no FK to joke_candidate) so that
 * retention or future purges do not cascade into this table.
 */
@Entity
@Table(name = "joke_candidate_rating")
public class JokeCandidateRating {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "candidate_id", nullable = false, updatable = false)
    private long candidateId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "first_result_id", nullable = false, updatable = false)
    private UUID firstResultId;

    @Column(name = "first_user_score", nullable = false, updatable = false)
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int firstUserScore;

    @Column(name = "result_id", nullable = false)
    private UUID resultId;

    @Column(name = "user_score", nullable = false)
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int userScore;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected JokeCandidateRating() {
    }

    JokeCandidateRating(long candidateId, String ownerUserId,
                         UUID resultId, int userScore, Instant now) {
        this.candidateId = candidateId;
        this.ownerUserId = ownerUserId;
        this.firstResultId = resultId;
        this.firstUserScore = userScore;
        this.resultId = resultId;
        this.userScore = userScore;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void updateCurrent(UUID newResultId, int newUserScore, Instant now) {
        this.resultId = newResultId;
        this.userScore = newUserScore;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public long getCandidateId() {
        return candidateId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public UUID getFirstResultId() {
        return firstResultId;
    }

    public int getFirstUserScore() {
        return firstUserScore;
    }

    public UUID getResultId() {
        return resultId;
    }

    public int getUserScore() {
        return userScore;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
