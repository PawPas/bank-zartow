package pl.bankzartow.arena;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Mutable Elo projection for one candidate within a ranking scope (epic E-AR, task T-040).
 *
 * <p>The identity triple {@code (owner_user_id, ranking_scope, candidate_id)} is unique
 * and never changes after creation. The rating counters (elo, wins, losses, draws,
 * comparison_count, negative_count) are updated atomically by the voting service (T-042).
 *
 * <p>{@code candidate_id} references {@code joke_candidate} without an FK constraint —
 * same module-independence rationale as in {@link JokeComparison}.
 */
@Entity
@Table(name = "user_joke_rating")
public class UserJokeRating {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "ranking_scope", nullable = false, updatable = false)
    private String rankingScope;

    @Column(name = "candidate_id", nullable = false, updatable = false)
    private Long candidateId;

    @Column(nullable = false)
    private BigDecimal elo;

    @Column(nullable = false)
    private int wins;

    @Column(nullable = false)
    private int losses;

    @Column(nullable = false)
    private int draws;

    @Column(name = "comparison_count", nullable = false)
    private int comparisonCount;

    @Column(name = "negative_count", nullable = false)
    private int negativeCount;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "algorithm_version")
    private String algorithmVersion;

    protected UserJokeRating() {
    }

    public UserJokeRating(
            String ownerUserId,
            String rankingScope,
            Long candidateId,
            BigDecimal elo,
            Instant updatedAt,
            String algorithmVersion) {
        this.ownerUserId = ownerUserId;
        this.rankingScope = rankingScope;
        this.candidateId = candidateId;
        this.elo = elo;
        this.wins = 0;
        this.losses = 0;
        this.draws = 0;
        this.comparisonCount = 0;
        this.negativeCount = 0;
        this.updatedAt = updatedAt;
        this.algorithmVersion = algorithmVersion;
    }

    public Long getId() {
        return id;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public String getRankingScope() {
        return rankingScope;
    }

    public Long getCandidateId() {
        return candidateId;
    }

    public BigDecimal getElo() {
        return elo;
    }

    public void setElo(BigDecimal elo) {
        this.elo = elo;
    }

    public int getWins() {
        return wins;
    }

    public void setWins(int wins) {
        this.wins = wins;
    }

    public int getLosses() {
        return losses;
    }

    public void setLosses(int losses) {
        this.losses = losses;
    }

    public int getDraws() {
        return draws;
    }

    public void setDraws(int draws) {
        this.draws = draws;
    }

    public int getComparisonCount() {
        return comparisonCount;
    }

    public void setComparisonCount(int comparisonCount) {
        this.comparisonCount = comparisonCount;
    }

    public int getNegativeCount() {
        return negativeCount;
    }

    public void setNegativeCount(int negativeCount) {
        this.negativeCount = negativeCount;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getAlgorithmVersion() {
        return algorithmVersion;
    }

    public void setAlgorithmVersion(String algorithmVersion) {
        this.algorithmVersion = algorithmVersion;
    }
}
