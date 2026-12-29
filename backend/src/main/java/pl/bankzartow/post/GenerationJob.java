package pl.bankzartow.post;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "generation_job")
public class GenerationJob {

    @Id
    @Column(name = "generation_id", nullable = false, updatable = false)
    private String generationId;

    @Column(name = "joke_id", nullable = false, updatable = false)
    private Long jokeId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private String ownerUserId;

    @Column(name = "input_version_hash", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String inputVersionHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GenerationJobStatus status;

    @Column
    private String stage;

    @Column(name = "error_type")
    private String errorType;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "input_joke_version_id", updatable = false)
    private Long inputJokeVersionId;

    protected GenerationJob() {
    }

    GenerationJob(String generationId, Long jokeId, String ownerUserId,
                  String inputVersionHash, Instant startedAt, Long inputJokeVersionId) {
        this.generationId = generationId;
        this.jokeId = jokeId;
        this.ownerUserId = ownerUserId;
        this.inputVersionHash = inputVersionHash;
        this.status = GenerationJobStatus.RUNNING;
        this.startedAt = startedAt;
        this.inputJokeVersionId = inputJokeVersionId;
    }

    void complete(Instant now) {
        this.status = GenerationJobStatus.COMPLETED;
        this.finishedAt = now;
    }

    void fail(String errorType, Instant now) {
        this.status = GenerationJobStatus.FAILED;
        this.errorType = errorType;
        this.finishedAt = now;
    }

    void updateStage(String stageName) {
        this.stage = stageName;
    }

    public String getGenerationId() {
        return generationId;
    }

    public Long getJokeId() {
        return jokeId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public String getInputVersionHash() {
        return inputVersionHash;
    }

    public GenerationJobStatus getStatus() {
        return status;
    }

    public String getStage() {
        return stage;
    }

    public String getErrorType() {
        return errorType;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Long getInputJokeVersionId() {
        return inputJokeVersionId;
    }
}
