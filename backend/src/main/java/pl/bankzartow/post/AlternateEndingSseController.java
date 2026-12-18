package pl.bankzartow.post;

import java.io.IOException;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeService;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

/**
 * SSE endpoint that streams alternate-ending proposals for a joke.
 *
 * <p>Bridge between {@link AlternateEndingsService} ({@link reactor.core.publisher.Flux})
 * and Spring MVC ({@link SseEmitter}). The application stays on Spring MVC; only Reactor
 * types are used here (no WebFlux server, no R2DBC). The active generator is the
 * {@link MockAlternateEndingsGenerator} from T-009 — no real AI provider is used or
 * required. A future real adapter (T-012) overrides the mock without changing this controller.
 *
 * <p>SSE event contract (for T-011):
 * <ul>
 *   <li>{@code event: proposal} — one per proposal; data: {@link AlternateEndingProposalEvent} JSON.</li>
 *   <li>{@code event: error} — on timeout, limit exceeded, proposal too long, or source failure;
 *       data: {@link AlternateEndingErrorEvent} JSON. The stream always ends with an event,
 *       never silently.</li>
 * </ul>
 *
 * <p>Each proposal emitted in SSE is persisted as a {@code JokeCandidate} (T-038). A write
 * failure degrades gracefully: the SSE event is still sent with {@code candidateId=null}.
 *
 * <p>One {@link GenerationTelemetry} row is written per generation run at completion
 * (success or error) with pipeline metadata only — no joke content (T-048).
 */
@RestController
@RequestMapping("/api/jokes")
public class AlternateEndingSseController {

    private static final Logger log = LoggerFactory.getLogger(AlternateEndingSseController.class);

    private final JokeService jokeService;
    private final AlternateEndingsService alternateEndingsService;
    private final CandidateWriteService candidateWriteService;
    private final GenerationTelemetryService generationTelemetryService;
    private final PipelineProperties pipelineProperties;
    private final LlmBudgetGuardService budgetGuardService;
    private final Duration heartbeatInterval;

    public AlternateEndingSseController(JokeService jokeService,
                                        AlternateEndingsService alternateEndingsService,
                                        CandidateWriteService candidateWriteService,
                                        AlternateEndingsProperties properties,
                                        GenerationTelemetryService generationTelemetryService,
                                        PipelineProperties pipelineProperties,
                                        LlmBudgetGuardService budgetGuardService) {
        this.jokeService = jokeService;
        this.alternateEndingsService = alternateEndingsService;
        this.candidateWriteService = candidateWriteService;
        this.generationTelemetryService = generationTelemetryService;
        this.pipelineProperties = pipelineProperties;
        this.budgetGuardService = budgetGuardService;
        this.heartbeatInterval = properties.heartbeatInterval();
    }

    /**
     * Streams alternate-ending proposals as Server-Sent Events.
     *
     * <p>The joke lookup (which may throw {@link pl.bankzartow.joke.JokeNotFoundException} → 404)
     * happens before the emitter is created, so pre-stream errors are returned as
     * {@code ProblemDetail} in the normal HTTP response (not as an SSE event on an open stream).
     *
     * @param id joke id
     * @param principal authenticated owner; name is the owner's email (D-AR-1)
     * @return SSE emitter producing {@code proposal} and {@code error} events
     */
    @GetMapping(value = "/{id}/alternate-endings/stream",
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable long id, Principal principal) {
        Joke joke = jokeService.get(id);
        AlternateEndingsRequest request = buildRequest(joke);
        String ownerUserId = principal.getName();

        String generationId = UUID.randomUUID().toString();
        String writerModel = alternateEndingsService.writerModelName();
        String writerPromptVersion = alternateEndingsService.writerPromptVersion();
        Instant startTime = Instant.now();
        AtomicInteger candidateCount = new AtomicInteger(0);

        SseEmitter emitter = new SseEmitter(0L); // timeout managed by AlternateEndingsService

        try {
            budgetGuardService.ensureWithinBudget();
        } catch (BudgetExceededException e) {
            handleError(emitter, e);
            return emitter;
        }

        Disposable subscription = alternateEndingsService.generate(request)
                .contextWrite(ctx -> ctx.put("generationId", generationId)
                                        .put("ownerUserId", ownerUserId))
                .subscribe(
                        event -> {
                            if (event instanceof GenerationEvent.EndingProposed ep) {
                                sendProposal(emitter, ep.ending(), ownerUserId, joke.getId(),
                                        request.intro(), generationId, writerModel, writerPromptVersion);
                                candidateCount.incrementAndGet();
                            } else if (event instanceof GenerationEvent.StageReached sr) {
                                sendStage(emitter, sr.stageName());
                            }
                        },
                        error -> {
                            recordTelemetry(generationId, writerModel, ownerUserId,
                                    candidateCount.get(), startTime, mapErrorType(error));
                            handleError(emitter, error);
                        },
                        () -> {
                            recordTelemetry(generationId, writerModel, ownerUserId,
                                    candidateCount.get(), startTime, null);
                            emitter.complete();
                        });

        Disposable heartbeat = Flux.interval(heartbeatInterval)
                .subscribe(tick -> sendHeartbeat(emitter));

        // The callbacks below dispose both the upstream subscription and the heartbeat
        // on any exit path. Even if a synchronous source fires send()/complete() inside
        // subscribe() above, ResponseBodyEmitter buffers early data until the async context
        // is initialised, and onCompletion fires later (async), so dispose() is always a
        // safe no-op then. heartbeat is assigned before onCompletion can fire.
        emitter.onCompletion(() -> { subscription.dispose(); heartbeat.dispose(); });
        emitter.onTimeout(() -> { subscription.dispose(); heartbeat.dispose(); });
        emitter.onError(ignored -> { subscription.dispose(); heartbeat.dispose(); });

        return emitter;
    }

    /**
     * Builds the generation request from the joke's current state.
     * When split is set: extracts actual intro and original ending (D-27-3: code points).
     * When split is not set: uses full content as intro and empty string as originalEnding
     * (D-27-2 option a — generation remains available; UI shows a soft nudge).
     */
    private static AlternateEndingsRequest buildRequest(Joke joke) {
        String content = joke.getContent();
        Integer splitStart = joke.getPunchlineStart();
        if (splitStart == null) {
            return new AlternateEndingsRequest(content, "");
        }
        int utf16Offset = content.offsetByCodePoints(0, splitStart);
        String intro = content.substring(0, utf16Offset);
        String originalEnding = content.substring(utf16Offset);
        return new AlternateEndingsRequest(intro, originalEnding);
    }

    private static void sendStage(SseEmitter emitter, String stageName) {
        try {
            emitter.send(SseEmitter.event()
                    .name("stage")
                    .data(new AlternateEndingStageEvent(stageName), MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected; onCompletion fires and cancels the subscription.
        }
    }

    private static void sendHeartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            // Emitter already completed or client disconnected.
        }
    }

    private void sendProposal(SseEmitter emitter, AlternateEnding ending,
                               String ownerUserId, long sourceJokeId, String setup,
                               String generationId, String writerModel, String writerPromptVersion) {
        Long candidateId = null;
        try {
            JokeCandidate candidate = candidateWriteService.saveOrFind(
                    ownerUserId, sourceJokeId, setup, ending.text(), generationId, writerModel,
                    writerPromptVersion);
            candidateId = candidate.getId();
        } catch (Exception e) {
            log.warn("Failed to persist AI proposal candidate ({}); sending without candidateId",
                    e.getClass().getSimpleName());
        }
        try {
            emitter.send(SseEmitter.event()
                    .name("proposal")
                    .data(new AlternateEndingProposalEvent(ending.text(), candidateId),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected; onCompletion fires and cancels the subscription.
        }
    }

    private static String mapErrorType(Throwable error) {
        if (error instanceof BudgetExceededException) return "budgetExceeded";
        if (error instanceof AlternateEndingsException.Timeout) return "timeout";
        if (error instanceof AlternateEndingsException.LimitExceeded) return "limitExceeded";
        if (error instanceof AlternateEndingsException.ProposalTooLong) return "proposalTooLong";
        if (error instanceof AlternateEndingsException.SourceFailed) return "sourceFailed";
        return "error";
    }

    private static void handleError(SseEmitter emitter, Throwable error) {
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data(new AlternateEndingErrorEvent(mapErrorType(error), error.getMessage()),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ignored) {
            // Client already disconnected.
        } finally {
            emitter.complete();
        }
    }

    private void recordTelemetry(String generationId, String writerModel, String ownerUserId,
                                  int count, Instant startTime, String errorType) {
        long durationMs = Duration.between(startTime, Instant.now()).toMillis();
        generationTelemetryService.record(generationId, writerModel,
                pipelineProperties.analyzerEnabled(), pipelineProperties.criticEnabled(),
                pipelineProperties.doctorEnabled(), count, durationMs, errorType, ownerUserId);
    }
}
