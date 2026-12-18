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
 * Record of one configuration experiment trial, written BEFORE the model is called (T-061).
 * The (intro_hash, original_punchline_hash) pair is the input-version identifier; two trials
 * with different hashes cannot be compared because they represent different inputs.
 */
@Entity
@Table(name = "config_experiment_trial")
class ConfigExperimentTrial {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trial_id", nullable = false, updatable = false)
    private UUID trialId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "intro_hash", nullable = false, updatable = false)
    private String introHash;

    @Column(name = "original_punchline_hash", nullable = false, updatable = false)
    private String originalPunchlineHash;

    @Column(name = "config_label", nullable = false, updatable = false)
    private String configLabel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ConfigExperimentTrialStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConfigExperimentTrial() {
    }

    public Long getId() { return id; }
    public UUID getTrialId() { return trialId; }
    public String getOwnerUserId() { return ownerUserId; }
    public String getIntroHash() { return introHash; }
    public String getOriginalPunchlineHash() { return originalPunchlineHash; }
    public String getConfigLabel() { return configLabel; }
    public ConfigExperimentTrialStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }

    void setTrialId(UUID trialId) { this.trialId = trialId; }
    void setOwnerUserId(String ownerUserId) { this.ownerUserId = ownerUserId; }
    void setIntroHash(String introHash) { this.introHash = introHash; }
    void setOriginalPunchlineHash(String hash) { this.originalPunchlineHash = hash; }
    void setConfigLabel(String configLabel) { this.configLabel = configLabel; }
    void setStatus(ConfigExperimentTrialStatus status) { this.status = status; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
