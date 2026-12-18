package pl.bankzartow.arena;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Record of one AI-generated result within a config experiment trial (T-061).
 * Written AFTER the generation returns a punchline. If the generation returns nothing,
 * no occurrence is created and the trial is marked with ERROR status.
 *
 * <p>{@code candidate_id} is a loose reference — no FK constraint — so that
 * occurrences survive candidate deletion or anonymization (same rationale as
 * joke_comparison referencing joke_candidate without a FK).
 */
@Entity
@Table(name = "config_experiment_occurrence")
class ConfigExperimentOccurrence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trial_id", nullable = false, updatable = false)
    private UUID trialId;

    @Column(name = "generation_id", nullable = false, updatable = false)
    private String generationId;

    @Column(nullable = false, updatable = false)
    private int position;

    @Column(name = "candidate_id", nullable = false, updatable = false)
    private Long candidateId;

    @Column(name = "config_label", nullable = false, updatable = false)
    private String configLabel;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConfigExperimentOccurrence() {
    }

    public Long getId() { return id; }
    public UUID getTrialId() { return trialId; }
    public String getGenerationId() { return generationId; }
    public int getPosition() { return position; }
    public Long getCandidateId() { return candidateId; }
    public String getConfigLabel() { return configLabel; }
    public String getOwnerUserId() { return ownerUserId; }
    public Instant getCreatedAt() { return createdAt; }

    void setTrialId(UUID trialId) { this.trialId = trialId; }
    void setGenerationId(String generationId) { this.generationId = generationId; }
    void setPosition(int position) { this.position = position; }
    void setCandidateId(Long candidateId) { this.candidateId = candidateId; }
    void setConfigLabel(String configLabel) { this.configLabel = configLabel; }
    void setOwnerUserId(String ownerUserId) { this.ownerUserId = ownerUserId; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
