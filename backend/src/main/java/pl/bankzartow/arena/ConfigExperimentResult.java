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
 * Result of comparing two config experiment trials (T-061).
 *
 * <p>IDENTICAL: both trials produced the same first candidate (saveOrFind deduplicated
 * them); no ArenaDuel, no vote, no Elo change.
 *
 * <p>PENDING_VOTE: different first candidates were produced; an ArenaDuel was created
 * with randomly assigned A/B slots. {@code config_a_in_duel_slot_a} records which
 * slot trialA's candidate ended up in, so the winning label can be derived from
 * JokeComparison.result() without knowledge of the original random toss.
 */
@Entity
@Table(name = "config_experiment_result")
class ConfigExperimentResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trial_a_id", nullable = false, updatable = false)
    private UUID trialAId;

    @Column(name = "trial_b_id", nullable = false, updatable = false)
    private UUID trialBId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ConfigExperimentResultStatus status;

    @Column(name = "duel_id", updatable = false)
    private UUID duelId;

    @Column(name = "config_a_in_duel_slot_a", updatable = false)
    private Boolean configAInDuelSlotA;

    @Column(name = "winner_label")
    private String winnerLabel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConfigExperimentResult() {
    }

    public Long getId() { return id; }
    public UUID getTrialAId() { return trialAId; }
    public UUID getTrialBId() { return trialBId; }
    public String getOwnerUserId() { return ownerUserId; }
    public ConfigExperimentResultStatus getStatus() { return status; }
    public UUID getDuelId() { return duelId; }
    public Boolean getConfigAInDuelSlotA() { return configAInDuelSlotA; }
    public String getWinnerLabel() { return winnerLabel; }
    public Instant getCreatedAt() { return createdAt; }

    void setTrialAId(UUID trialAId) { this.trialAId = trialAId; }
    void setTrialBId(UUID trialBId) { this.trialBId = trialBId; }
    void setOwnerUserId(String ownerUserId) { this.ownerUserId = ownerUserId; }
    void setStatus(ConfigExperimentResultStatus status) { this.status = status; }
    void setDuelId(UUID duelId) { this.duelId = duelId; }
    void setConfigAInDuelSlotA(Boolean configAInDuelSlotA) { this.configAInDuelSlotA = configAInDuelSlotA; }
    void setWinnerLabel(String winnerLabel) { this.winnerLabel = winnerLabel; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
