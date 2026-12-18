package pl.bankzartow.post;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Records one {@link LlmCall} row per individual LLM call.
 * Never throws: a telemetry failure must not affect the generation response.
 */
@Service
public class LlmCallTelemetryService {

    private static final Logger log = LoggerFactory.getLogger(LlmCallTelemetryService.class);

    private final LlmCallRepository repository;

    public LlmCallTelemetryService(LlmCallRepository repository) {
        this.repository = repository;
    }

    public void record(String generationId, String role, String provider, String model,
                       String promptVersion, Integer inputTokens, Integer outputTokens,
                       long durationMs, String stopReason, String errorType, String ownerUserId) {
        try {
            repository.save(new LlmCall(
                    generationId, role, provider, model, promptVersion,
                    inputTokens, outputTokens, durationMs, stopReason, errorType,
                    ownerUserId, Instant.now()));
            log.debug("LLM call telemetry recorded: role={}, durationMs={}, errorType={}",
                    role, durationMs, errorType);
        } catch (Exception e) {
            log.warn("Failed to record LLM call telemetry ({})", e.getClass().getSimpleName());
        }
    }
}
