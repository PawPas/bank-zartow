package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * One occurrence of an ending proposal within a specific generation run.
 * Stores the AI composite score and pipeline metadata for that occurrence.
 *
 * <p>candidate_id is a logical reference to joke_candidate.id — no physical FK
 * so that retention-deleted candidates do not block this table.
 */
@Entity
@Table(name = "generation_result")
public class GenerationResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "generation_id", nullable = false, updatable = false)
    private String generationId;

    @Column(name = "position", nullable = false, updatable = false)
    private int position;

    @Column(name = "candidate_id", nullable = false, updatable = false)
    private long candidateId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "pipeline_mode", nullable = false, updatable = false)
    private String pipelineMode;

    @Column(name = "critic_model", updatable = false)
    private String criticModel;

    @Column(name = "critic_prompt_version", updatable = false)
    private String criticPromptVersion;

    @Column(name = "ai_composite_score", updatable = false)
    private Double aiCompositeScore;

    @Column(name = "ranker_score", updatable = false)
    private Integer rankerScore;

    @Column(name = "ranker_position", updatable = false)
    private Integer rankerPosition;

    protected GenerationResult() {
    }

    GenerationResult(String generationId, int position, long candidateId,
                     String ownerUserId, String pipelineMode,
                     String criticModel, String criticPromptVersion,
                     Double aiCompositeScore,
                     Integer rankerScore, Integer rankerPosition) {
        this.generationId = generationId;
        this.position = position;
        this.candidateId = candidateId;
        this.ownerUserId = ownerUserId;
        this.pipelineMode = pipelineMode;
        this.criticModel = criticModel;
        this.criticPromptVersion = criticPromptVersion;
        this.aiCompositeScore = aiCompositeScore;
        this.rankerScore = rankerScore;
        this.rankerPosition = rankerPosition;
    }

    public UUID getId() {
        return id;
    }

    public String getGenerationId() {
        return generationId;
    }

    public int getPosition() {
        return position;
    }

    public long getCandidateId() {
        return candidateId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public String getPipelineMode() {
        return pipelineMode;
    }

    public String getCriticModel() {
        return criticModel;
    }

    public String getCriticPromptVersion() {
        return criticPromptVersion;
    }

    public Double getAiCompositeScore() {
        return aiCompositeScore;
    }

    public Integer getRankerScore() {
        return rankerScore;
    }

    public Integer getRankerPosition() {
        return rankerPosition;
    }
}
