package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One row per generation run. Stores pipeline metadata only — no joke content.
 * Written at the end of each /alternate-endings/stream call, success or error.
 */
@Entity
@Table(name = "generation_telemetry")
public class GenerationTelemetry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "generation_id", nullable = false, updatable = false)
    private String generationId;

    @Column(name = "writer_model", updatable = false)
    private String writerModel;

    @Column(name = "analyzer_enabled", nullable = false, updatable = false)
    private boolean analyzerEnabled;

    @Column(name = "critic_enabled", nullable = false, updatable = false)
    private boolean criticEnabled;

    @Column(name = "doctor_enabled", nullable = false, updatable = false)
    private boolean doctorEnabled;

    @Column(name = "candidate_count", nullable = false, updatable = false)
    private int candidateCount;

    @Column(name = "duration_ms", nullable = false, updatable = false)
    private long durationMs;

    @Column(name = "error_type", updatable = false)
    private String errorType;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "relaxed_limit_count", nullable = false, updatable = false)
    private int relaxedLimitCount;

    @Column(name = "returned_mechanisms", updatable = false)
    private String returnedMechanisms;

    @Column(name = "ranker_outcome", updatable = false)
    private String rankerOutcome;

    @Column(name = "ranker_pool_count", nullable = false, updatable = false)
    private int rankerPoolCount;

    protected GenerationTelemetry() {
    }

    public GenerationTelemetry(
            String generationId,
            String writerModel,
            boolean analyzerEnabled,
            boolean criticEnabled,
            boolean doctorEnabled,
            int candidateCount,
            long durationMs,
            String errorType,
            String ownerUserId,
            Instant createdAt,
            int relaxedLimitCount,
            String returnedMechanisms,
            String rankerOutcome,
            int rankerPoolCount) {
        this.generationId = generationId;
        this.writerModel = writerModel;
        this.analyzerEnabled = analyzerEnabled;
        this.criticEnabled = criticEnabled;
        this.doctorEnabled = doctorEnabled;
        this.candidateCount = candidateCount;
        this.durationMs = durationMs;
        this.errorType = errorType;
        this.ownerUserId = ownerUserId;
        this.createdAt = createdAt;
        this.relaxedLimitCount = relaxedLimitCount;
        this.returnedMechanisms = returnedMechanisms;
        this.rankerOutcome = rankerOutcome;
        this.rankerPoolCount = rankerPoolCount;
    }

    public Long getId() { return id; }
    public String getGenerationId() { return generationId; }
    public String getWriterModel() { return writerModel; }
    public boolean isAnalyzerEnabled() { return analyzerEnabled; }
    public boolean isCriticEnabled() { return criticEnabled; }
    public boolean isDoctorEnabled() { return doctorEnabled; }
    public int getCandidateCount() { return candidateCount; }
    public long getDurationMs() { return durationMs; }
    public String getErrorType() { return errorType; }
    public String getOwnerUserId() { return ownerUserId; }
    public Instant getCreatedAt() { return createdAt; }
    public int getRelaxedLimitCount() { return relaxedLimitCount; }
    public String getReturnedMechanisms() { return returnedMechanisms; }
    public String getRankerOutcome() { return rankerOutcome; }
    public int getRankerPoolCount() { return rankerPoolCount; }
}
