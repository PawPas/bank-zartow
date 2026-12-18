package pl.bankzartow.arena;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Authoritative record of an arena duel session created by POST /api/arena/duels (T-058).
 *
 * <p>Persisting the mode here (rather than deriving it at vote time from candidate data)
 * prevents ARENA_JOKES duels from being misclassified as ARENA_PUNCHLINES when both
 * candidates happen to share a setupGroupId (which is a valid ARENA_JOKES pairing).
 */
@Entity
@Table(name = "arena_duel")
public class ArenaDuel {

    @Id
    @Column(name = "duel_id", nullable = false, updatable = false)
    private UUID duelId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ArenaMode mode;

    @Column(name = "candidate_a_id", nullable = false, updatable = false)
    private Long candidateAId;

    @Column(name = "candidate_b_id", nullable = false, updatable = false)
    private Long candidateBId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ArenaDuel() {
    }

    public ArenaDuel(UUID duelId, String ownerUserId, ArenaMode mode,
                     Long candidateAId, Long candidateBId, Instant createdAt) {
        this.duelId = duelId;
        this.ownerUserId = ownerUserId;
        this.mode = mode;
        this.candidateAId = candidateAId;
        this.candidateBId = candidateBId;
        this.createdAt = createdAt;
    }

    public UUID getDuelId() {
        return duelId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public ArenaMode getMode() {
        return mode;
    }

    public Long getCandidateAId() {
        return candidateAId;
    }

    public Long getCandidateBId() {
        return candidateBId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
