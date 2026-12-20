package pl.bankzartow.post;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Sinks;

/**
 * In-memory replay sink registry for active background generations. Each RUNNING job has a
 * replay sink that buffers every emitted event. Late subscribers (reconnects) receive all
 * buffered events first, then future events as they arrive. Sinks survive for the application
 * lifetime (or until the app restarts), so short-lived reconnects always find the right sink.
 */
@Component
class GenerationJobStore {

    private final ConcurrentHashMap<String, Sinks.Many<GenerationEvent>> activeSinks =
            new ConcurrentHashMap<>();

    // TODO: activeSinks grows unboundedly — completed/failed sinks are never evicted.
    // Fix in a future cleanup task: remove sinks when their job reaches a terminal state.
    Sinks.Many<GenerationEvent> createSink(String generationId) {
        Sinks.Many<GenerationEvent> sink = Sinks.many().replay().all();
        activeSinks.put(generationId, sink);
        return sink;
    }

    Optional<Sinks.Many<GenerationEvent>> getSink(String generationId) {
        return Optional.ofNullable(activeSinks.get(generationId));
    }

    /** Removes the sink for the given generation, simulating an app restart in tests. */
    void evictSink(String generationId) {
        activeSinks.remove(generationId);
    }
}
