package pl.bankzartow.post;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Records one {@link GenerationTelemetry} row per generation run.
 * Never throws: a telemetry failure must not affect the SSE response.
 */
@Service
public class GenerationTelemetryService {

    private static final Logger log = LoggerFactory.getLogger(GenerationTelemetryService.class);

    private final GenerationTelemetryRepository repository;

    public GenerationTelemetryService(GenerationTelemetryRepository repository) {
        this.repository = repository;
    }

    public void record(String generationId, String writerModel,
                       boolean analyzerEnabled, boolean criticEnabled, boolean doctorEnabled,
                       int candidateCount, long durationMs, String errorType, String ownerUserId,
                       int relaxedLimitCount, String returnedMechanisms,
                       String rankerOutcome, int rankerPoolCount) {
        try {
            repository.save(new GenerationTelemetry(
                    generationId, writerModel,
                    analyzerEnabled, criticEnabled, doctorEnabled,
                    candidateCount, durationMs, errorType, ownerUserId, Instant.now(),
                    relaxedLimitCount, returnedMechanisms, rankerOutcome, rankerPoolCount));
            log.debug("Generation telemetry recorded: generationId={}, candidateCount={}, errorType={}",
                    generationId, candidateCount, errorType);
        } catch (Exception e) {
            log.warn("Failed to record generation telemetry ({})", e.getClass().getSimpleName());
        }
    }
}
