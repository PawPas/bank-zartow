package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "generation_candidate")
public class GenerationCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "generation_id", nullable = false, updatable = false)
    private String generationId;

    @Column(nullable = false, updatable = false)
    private String punchline;

    @Column(nullable = false, updatable = false)
    private String technique;

    @Column(nullable = false, updatable = false)
    private String provider;

    @Column(nullable = false, updatable = false)
    private String model;

    @Column(name = "prompt_version", nullable = false, updatable = false)
    private String promptVersion;

    @Column(name = "rejection_stage")
    private String rejectionStage;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "ai_composite_score")
    private Double aiCompositeScore;

    @Column(name = "ranker_score")
    private Integer rankerScore;

    @Column(name = "ranker_position")
    private Integer rankerPosition;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;

    protected GenerationCandidate() {
    }

    GenerationCandidate(String generationId,
                        String punchline,
                        String technique,
                        String provider,
                        String model,
                        String promptVersion,
                        Instant createdAt) {
        this.generationId = generationId;
        this.punchline = punchline;
        this.technique = technique;
        this.provider = provider;
        this.model = model;
        this.promptVersion = promptVersion;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getGenerationId() { return generationId; }
    public String getPunchline() { return punchline; }
    public String getTechnique() { return technique; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public String getPromptVersion() { return promptVersion; }
    public String getRejectionStage() { return rejectionStage; }
    public String getRejectionReason() { return rejectionReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Double getAiCompositeScore() { return aiCompositeScore; }
    public Integer getRankerScore() { return rankerScore; }
    public Integer getRankerPosition() { return rankerPosition; }
    public Instant getDismissedAt() { return dismissedAt; }

    void markRejected(String stage, String reason) {
        this.rejectionStage = stage;
        this.rejectionReason = reason;
    }

    void setAiCompositeScore(Double score) {
        this.aiCompositeScore = score;
    }

    void setRankerScore(Integer score) {
        this.rankerScore = score;
    }

    void setRankerPosition(Integer position) {
        this.rankerPosition = position;
    }

    void dismiss(Instant now) {
        if (this.dismissedAt == null) {
            this.dismissedAt = now;
        }
    }
}
