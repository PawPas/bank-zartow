package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One row per individual LLM call. Stores metadata only — no prompt/response content.
 */
@Entity
@Table(name = "llm_call")
public class LlmCall {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "generation_id", updatable = false)
    private String generationId;

    @Column(name = "role", nullable = false, updatable = false)
    private String role;

    @Column(name = "provider", nullable = false, updatable = false)
    private String provider;

    @Column(name = "model", nullable = false, updatable = false)
    private String model;

    @Column(name = "prompt_version", updatable = false)
    private String promptVersion;

    @Column(name = "input_tokens", updatable = false)
    private Integer inputTokens;

    @Column(name = "output_tokens", updatable = false)
    private Integer outputTokens;

    @Column(name = "duration_ms", nullable = false, updatable = false)
    private long durationMs;

    @Column(name = "stop_reason", updatable = false)
    private String stopReason;

    @Column(name = "error_type", updatable = false)
    private String errorType;

    @Column(name = "owner_user_id", updatable = false)
    private String ownerUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LlmCall() {
    }

    public LlmCall(String generationId, String role, String provider, String model,
                   String promptVersion, Integer inputTokens, Integer outputTokens,
                   long durationMs, String stopReason, String errorType,
                   String ownerUserId, Instant createdAt) {
        this.generationId = generationId;
        this.role = role;
        this.provider = provider;
        this.model = model;
        this.promptVersion = promptVersion;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.durationMs = durationMs;
        this.stopReason = stopReason;
        this.errorType = errorType;
        this.ownerUserId = ownerUserId;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getGenerationId() { return generationId; }
    public String getRole() { return role; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public String getPromptVersion() { return promptVersion; }
    public Integer getInputTokens() { return inputTokens; }
    public Integer getOutputTokens() { return outputTokens; }
    public long getDurationMs() { return durationMs; }
    public String getStopReason() { return stopReason; }
    public String getErrorType() { return errorType; }
    public String getOwnerUserId() { return ownerUserId; }
    public Instant getCreatedAt() { return createdAt; }
}
