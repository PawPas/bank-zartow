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
import java.util.UUID;

/**
 * Immutable record of one completed Arena duel (epic E-AR, task T-040).
 *
 * <p>Append-only by design (D-AR-4): all columns are declared {@code updatable = false}
 * and no UPDATE/DELETE path exists in this module. T-042 is the only writer.
 *
 * <p>{@code candidate_a_id} and {@code candidate_b_id} reference {@code joke_candidate}
 * without FK constraints — same module-independence rationale as {@code source_joke_id}
 * in {@link JokeCandidate}: arena rows must survive candidate deletion without cascades.
 *
 * <p>{@code sequence} is a {@code bigserial} column whose value is assigned by the
 * database; JPA never writes it ({@code insertable = false}).
 */
@Entity
@Table(name = "joke_comparison")
public class JokeComparison {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "duel_id", nullable = false, updatable = false)
    private UUID duelId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "candidate_a_id", nullable = false, updatable = false)
    private Long candidateAId;

    @Column(name = "candidate_b_id", nullable = false, updatable = false)
    private Long candidateBId;

    @Enumerated(EnumType.STRING)
    @Column(name = "arena_mode", nullable = false, updatable = false)
    private ArenaMode arenaMode;

    @Column(name = "ranking_scope", nullable = false, updatable = false)
    private String rankingScope;

    @Column(nullable = false, updatable = false)
    private String language;

    @Column(name = "setup_group_id", updatable = false)
    private String setupGroupId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ComparisonResult result;

    @Column(name = "optional_reason", updatable = false)
    private String optionalReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Assigned by the database (bigserial); never written by JPA. */
    @Column(nullable = false, insertable = false, updatable = false)
    private Long sequence;

    @Column(name = "rating_algorithm_version", nullable = false, updatable = false)
    private String ratingAlgorithmVersion;

    protected JokeComparison() {
    }

    public JokeComparison(
            UUID duelId,
            String ownerUserId,
            Long candidateAId,
            Long candidateBId,
            ArenaMode arenaMode,
            String rankingScope,
            String language,
            String setupGroupId,
            ComparisonResult result,
            String optionalReason,
            Instant createdAt,
            String ratingAlgorithmVersion) {
        this.duelId = duelId;
        this.ownerUserId = ownerUserId;
        this.candidateAId = candidateAId;
        this.candidateBId = candidateBId;
        this.arenaMode = arenaMode;
        this.rankingScope = rankingScope;
        this.language = language;
        this.setupGroupId = setupGroupId;
        this.result = result;
        this.optionalReason = optionalReason;
        this.createdAt = createdAt;
        this.ratingAlgorithmVersion = ratingAlgorithmVersion;
    }

    public Long getId() {
        return id;
    }

    public UUID getDuelId() {
        return duelId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public Long getCandidateAId() {
        return candidateAId;
    }

    public Long getCandidateBId() {
        return candidateBId;
    }

    public ArenaMode getArenaMode() {
        return arenaMode;
    }

    public String getRankingScope() {
        return rankingScope;
    }

    public String getLanguage() {
        return language;
    }

    public String getSetupGroupId() {
        return setupGroupId;
    }

    public ComparisonResult getResult() {
        return result;
    }

    public String getOptionalReason() {
        return optionalReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Long getSequence() {
        return sequence;
    }

    public String getRatingAlgorithmVersion() {
        return ratingAlgorithmVersion;
    }
}
