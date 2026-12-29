package pl.bankzartow.post;

import java.io.IOException;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeService;
import pl.bankzartow.joke.JokeVersion;
import pl.bankzartow.joke.JokeVersionService;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

/**
 * Two-endpoint SSE architecture for alternate endings (T-068).
 *
 * <ul>
 *   <li>{@code POST /{id}/alternate-endings/start} — creates or attaches to an existing RUNNING
 *       background generation for the given joke version; returns a {@code generationId}.</li>
 *   <li>{@code GET  /{id}/alternate-endings/stream?generationId=...} — SSE view of a job:
 *       replays past events and streams future ones; client disconnect does NOT cancel the
 *       background generation.</li>
 * </ul>
 *
 * <p>The generation runs on {@link Schedulers#boundedElastic()} independently of any SSE
 * connection. Each active job has a replay sink ({@link Sinks.Many}) that buffers every event;
 * late subscribers receive the full event history followed by live events.
 */
@RestController
@RequestMapping("/api/jokes")
public class AlternateEndingSseController {

    private static final Logger log = LoggerFactory.getLogger(AlternateEndingSseController.class);

    private final JokeService jokeService;
    private final AlternateEndingsService alternateEndingsService;
    private final CandidateWriteService candidateWriteService;
    private final JokeCandidateRepository candidateRepository;
    private final GenerationJobService generationJobService;
    private final GenerationJobStore jobStore;
    private final GenerationTelemetryService generationTelemetryService;
    private final GenerationTelemetryRepository generationTelemetryRepository;
    private final GenerationResultService generationResultService;
    private final GenerationCandidateRepository generationCandidateRepository;
    private final GenerationCandidateRatingRepository generationCandidateRatingRepository;
    private final PipelineProperties pipelineProperties;
    private final LlmBudgetGuardService budgetGuardService;
    private final JokeVersionService jokeVersionService;
    private final Duration heartbeatInterval;
    private final Duration jobTimeout;

    public AlternateEndingSseController(JokeService jokeService,
                                        AlternateEndingsService alternateEndingsService,
                                        CandidateWriteService candidateWriteService,
                                        JokeCandidateRepository candidateRepository,
                                        GenerationJobService generationJobService,
                                        GenerationJobStore jobStore,
                                        AlternateEndingsProperties properties,
                                        GenerationTelemetryService generationTelemetryService,
                                        GenerationTelemetryRepository generationTelemetryRepository,
                                        PipelineProperties pipelineProperties,
                                        LlmBudgetGuardService budgetGuardService,
                                        GenerationResultService generationResultService,
                                        GenerationCandidateRepository generationCandidateRepository,
                                        GenerationCandidateRatingRepository generationCandidateRatingRepository,
                                        JokeVersionService jokeVersionService) {
        this.jokeService = jokeService;
        this.alternateEndingsService = alternateEndingsService;
        this.candidateWriteService = candidateWriteService;
        this.candidateRepository = candidateRepository;
        this.generationJobService = generationJobService;
        this.jobStore = jobStore;
        this.generationTelemetryService = generationTelemetryService;
        this.generationTelemetryRepository = generationTelemetryRepository;
        this.generationResultService = generationResultService;
        this.generationCandidateRepository = generationCandidateRepository;
        this.generationCandidateRatingRepository = generationCandidateRatingRepository;
        this.pipelineProperties = pipelineProperties;
        this.budgetGuardService = budgetGuardService;
        this.jokeVersionService = jokeVersionService;
        this.heartbeatInterval = properties.heartbeatInterval();
        this.jobTimeout = properties.jobTimeout();
    }

    /**
     * Creates a new background generation for the current joke version, or returns the
     * {@code generationId} of an already-RUNNING generation for the same joke + version.
     * Never starts a second concurrent generation for the same content.
     *
     * <p>When the optional {@code version} field is present, the endpoint verifies it
     * against the current joke version <em>before</em> creating any job. A mismatch
     * returns 409 with zero side effects — no job is created, no model is called.
     * Omitting {@code version} (or sending {@code {}}) preserves the original behaviour
     * for backward compatibility with older clients.
     */
    @PostMapping("/{id}/alternate-endings/start")
    public ResponseEntity<StartGenerationResponse> startGeneration(
            @PathVariable long id,
            @RequestBody(required = false) StartAlternateEndingsRequest body,
            Principal principal) {
        Joke joke = jokeService.get(id);

        if (body != null && body.version() != null
                && !body.version().equals(joke.getVersion())) {
            throw new GenerationVersionConflictException(id, body.version(), joke.getVersion());
        }

        AlternateEndingsRequest request = buildRequest(joke);
        String ownerUserId = principal.getName();
        String inputVersionHash = InputVersionHasher.sha256Hex(
                CandidateWriteService.computeContentHash(
                        request.intro(), request.originalEnding()));

        JokeVersion inputVersion = jokeVersionService.snapshot(joke, "BEFORE_GENERATION");

        Instant startTime = Instant.now();
        String newGenerationId = UUID.randomUUID().toString();

        GenerationJob job = generationJobService.startOrFindRunning(
                newGenerationId, joke.getId(), ownerUserId, inputVersionHash, startTime,
                inputVersion.getId());

        boolean isNew = job.getGenerationId().equals(newGenerationId);
        if (isNew) {
            try {
                budgetGuardService.ensureWithinBudget();
            } catch (BudgetExceededException e) {
                generationJobService.markFailed(job.getGenerationId(), "budgetExceeded", Instant.now());
                throw e;
            }
            Sinks.Many<GenerationEvent> sink = jobStore.createSink(job.getGenerationId());
            launchBackgroundGeneration(job.getGenerationId(), request, joke.getId(),
                    ownerUserId, sink, startTime);
        }

        return ResponseEntity.ok(new StartGenerationResponse(job.getGenerationId()));
    }

    /**
     * SSE endpoint: attaches to an existing job via its {@code generationId}.
     * Replays all events recorded so far and then streams future events.
     * Disconnecting does NOT cancel the background generation.
     */
    @GetMapping(value = "/{id}/alternate-endings/stream",
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable long id,
                             @RequestParam String generationId,
                             Principal principal) {
        GenerationJob job = generationJobService.findById(generationId)
                .orElseThrow(() -> new GenerationJobNotFoundException(generationId));

        if (!job.getOwnerUserId().equals(principal.getName())) {
            throw new GenerationJobNotFoundException(generationId);
        }

        if (job.getJokeId() != id) {
            throw new GenerationJobNotFoundException(generationId);
        }

        SseEmitter emitter = new SseEmitter(0L);

        Optional<Sinks.Many<GenerationEvent>> sinkOpt = jobStore.getSink(generationId);
        if (sinkOpt.isPresent()) {
            attachToSink(emitter, sinkOpt.get());
        } else {
            reconstructFromDb(emitter, job);
        }

        return emitter;
    }

    /**
     * Returns the full candidate pool for a generation, including rejected entries.
     * Authorisation is identical to the SSE stream endpoint.
     * An empty list (classic mode or no saved candidates) is a valid 200 response.
     */
    @GetMapping("/{id}/alternate-endings/{generationId}/candidates")
    public ResponseEntity<List<GenerationCandidateDto>> candidates(
            @PathVariable long id,
            @PathVariable String generationId,
            Principal principal) {
        GenerationJob job = generationJobService.findById(generationId)
                .orElseThrow(() -> new GenerationJobNotFoundException(generationId));
        if (!job.getOwnerUserId().equals(principal.getName())) {
            throw new GenerationJobNotFoundException(generationId);
        }
        if (job.getJokeId() != id) {
            throw new GenerationJobNotFoundException(generationId);
        }
        List<GenerationCandidate> candidates = generationCandidateRepository
                .findByGenerationIdOrderByIdAsc(generationId);
        List<Long> candidateIds = candidates.stream().map(GenerationCandidate::getId).toList();
        Map<Long, Integer> userScores = generationCandidateRatingRepository
                .findUserScoresByCandidateIds(candidateIds, job.getOwnerUserId());
        List<GenerationCandidateDto> dtos = candidates.stream()
                .map(c -> new GenerationCandidateDto(
                        c.getId(),
                        c.getPunchline(),
                        c.getTechnique(),
                        c.getRejectionStage() == null ? "ACCEPTED" : "REJECTED",
                        c.getRejectionStage(),
                        c.getRejectionReason(),
                        c.getAiCompositeScore(),
                        c.getRankerScore(),
                        c.getRankerPosition(),
                        userScores.get(c.getId())))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    /**
     * Returns the candidates from the most recent completed generation for a joke.
     * Returns an empty list (200) if the joke has no completed generation yet.
     * Only dismissed candidates (dismissed_at IS NOT NULL) are excluded.
     */
    @GetMapping("/{id}/candidates/latest")
    public ResponseEntity<List<GenerationCandidateDto>> latestCandidates(
            @PathVariable long id,
            Principal principal) {
        Optional<GenerationJob> jobOpt = generationJobService
                .findLatestCompleted(id, principal.getName());
        if (jobOpt.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }
        GenerationJob job = jobOpt.get();
        List<GenerationCandidate> candidates = generationCandidateRepository
                .findByGenerationIdAndDismissedAtIsNullOrderByIdAsc(job.getGenerationId());
        List<Long> candidateIds = candidates.stream().map(GenerationCandidate::getId).toList();
        Map<Long, Integer> userScores = generationCandidateRatingRepository
                .findUserScoresByCandidateIds(candidateIds, principal.getName());
        List<GenerationCandidateDto> dtos = candidates.stream()
                .map(c -> new GenerationCandidateDto(
                        c.getId(),
                        c.getPunchline(),
                        c.getTechnique(),
                        c.getRejectionStage() == null ? "ACCEPTED" : "REJECTED",
                        c.getRejectionStage(),
                        c.getRejectionReason(),
                        c.getAiCompositeScore(),
                        c.getRankerScore(),
                        c.getRankerPosition(),
                        userScores.get(c.getId())))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    /**
     * Soft-dismisses a generation candidate: sets dismissed_at = now() if not already set.
     * Idempotent — repeated calls on an already-dismissed candidate are a no-op (200).
     * Returns 404 if the candidate does not belong to the given joke or to the caller.
     */
    @PostMapping("/{id}/candidates/{candidateId}/dismiss")
    public ResponseEntity<Void> dismissCandidate(
            @PathVariable long id,
            @PathVariable long candidateId,
            Principal principal) {
        GenerationCandidate candidate = generationCandidateRepository.findById(candidateId)
                .orElseThrow(GenerationCandidateNotFoundException::new);
        GenerationJob job = generationJobService.findById(candidate.getGenerationId())
                .orElseThrow(GenerationCandidateNotFoundException::new);
        if (job.getJokeId() != id || !job.getOwnerUserId().equals(principal.getName())) {
            throw new GenerationCandidateNotFoundException();
        }
        candidate.dismiss(Instant.now());
        generationCandidateRepository.save(candidate);
        return ResponseEntity.ok().build();
    }

    // -------------------------------------------------------------------------
    // Background generation
    // -------------------------------------------------------------------------

    private void launchBackgroundGeneration(String generationId,
                                            AlternateEndingsRequest request,
                                            long jokeId, String ownerUserId,
                                            Sinks.Many<GenerationEvent> sink,
                                            Instant startTime) {
        String writerModel = alternateEndingsService.writerModelName();
        String writerPromptVersion = alternateEndingsService.writerPromptVersion();
        String criticModel = pipelineProperties.criticEnabled()
                ? alternateEndingsService.criticModelName() : null;
        String criticPromptVersion = pipelineProperties.criticEnabled()
                ? alternateEndingsService.criticPromptVersion() : null;
        AtomicInteger candidateCount = new AtomicInteger(0);
        java.util.concurrent.atomic.AtomicReference<GenerationEvent.SelectionMetadata> selectionMetadataRef =
                new java.util.concurrent.atomic.AtomicReference<>();

        // Extra outer deadline; fires only if the service-level timeout somehow fails.
        Mono<GenerationEvent> jobDeadline = Mono.delay(jobTimeout)
                .then(Mono.error(() -> new AlternateEndingsException.Timeout(jobTimeout)));

        alternateEndingsService.generate(request)
                .takeUntilOther(jobDeadline)
                .contextWrite(ctx -> ctx.put("generationId", generationId)
                                        .put("ownerUserId", ownerUserId))
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        event -> {
                            if (event instanceof GenerationEvent.EndingProposed ep) {
                                // Guard: joke was deleted mid-generation; job no longer exists.
                                if (generationJobService.findById(generationId).isEmpty()) {
                                    return;
                                }
                                Long candidateId = null;
                                try {
                                    var candidate = candidateWriteService.saveOrFind(
                                            ownerUserId, jokeId, request.intro(),
                                            ep.ending().text(), generationId,
                                            writerModel, writerPromptVersion);
                                    candidateId = candidate.getId();
                                } catch (Exception e) {
                                    log.warn("Failed to persist candidate ({}); continuing",
                                            e.getClass().getSimpleName());
                                }

                                // position is 0-indexed, taken BEFORE increment
                                int position = candidateCount.get();
                                String resultId = null;
                                if (candidateId != null) {
                                    try {
                                        GenerationResult result = generationResultService.save(
                                                generationId, position, candidateId, ownerUserId,
                                                pipelineProperties.mode(), criticModel,
                                                criticPromptVersion, ep.ending().compositeScore(),
                                                ep.ending().rankerScore(), ep.ending().rankerPosition());
                                        resultId = result.getId().toString();
                                    } catch (Exception e) {
                                        log.warn("Failed to persist generation_result ({}); continuing",
                                                e.getClass().getSimpleName());
                                    }
                                }

                                candidateCount.incrementAndGet();
                                // Re-emit with candidateId and resultId so SSE clients see them.
                                sink.tryEmitNext(new GenerationEvent.EndingProposed(
                                        ep.ending(), candidateId, resultId));
                            } else if (event instanceof GenerationEvent.StageReached sr) {
                                generationJobService.updateStage(generationId, sr.stageName());
                                sink.tryEmitNext(event);
                            } else if (event instanceof GenerationEvent.SelectionMetadata sm) {
                                selectionMetadataRef.set(sm);
                            } else {
                                sink.tryEmitNext(event);
                            }
                        },
                        error -> {
                            String errorType = mapErrorType(error);
                            Instant now = Instant.now();
                            generationJobService.markFailed(generationId, errorType, now);
                            recordTelemetry(generationId, writerModel, ownerUserId,
                                    candidateCount.get(), startTime, errorType, selectionMetadataRef.get());
                            sink.tryEmitError(error);
                        },
                        () -> {
                            Instant now = Instant.now();
                            generationJobService.markCompleted(generationId, now);
                            GenerationEvent.SelectionMetadata sm = selectionMetadataRef.get();
                            recordTelemetry(generationId, writerModel, ownerUserId,
                                    candidateCount.get(), startTime, null, sm);
                            String rankerOutcome = sm != null ? sm.rankerOutcome() : null;
                            sink.tryEmitNext(new GenerationEvent.GenerationCompleted(rankerOutcome));
                            sink.tryEmitComplete();
                        });
    }

    // -------------------------------------------------------------------------
    // SSE stream helpers
    // -------------------------------------------------------------------------

    private void attachToSink(SseEmitter emitter, Sinks.Many<GenerationEvent> sink) {
        Disposable heartbeat = Flux.interval(heartbeatInterval)
                .subscribe(tick -> sendHeartbeat(emitter));

        Disposable sseSubscription = sink.asFlux().subscribe(
                event -> {
                    if (event instanceof GenerationEvent.EndingProposed ep) {
                        sendProposalToClient(emitter, ep.ending().text(), ep.candidateId(), ep.resultId());
                    } else if (event instanceof GenerationEvent.StageReached sr) {
                        sendStage(emitter, sr.stageName());
                    } else if (event instanceof GenerationEvent.GenerationCompleted gc) {
                        sendDone(emitter, gc.rankerOutcome());
                    }
                },
                error -> {
                    heartbeat.dispose();
                    handleError(emitter, error);
                },
                () -> {
                    heartbeat.dispose();
                    emitter.complete();
                });

        // Disposing sseSubscription detaches this SSE observer from the sink.
        // The background generation and the sink itself are unaffected.
        emitter.onCompletion(() -> { sseSubscription.dispose(); heartbeat.dispose(); });
        emitter.onTimeout(() -> { sseSubscription.dispose(); heartbeat.dispose(); });
        emitter.onError(ignored -> { sseSubscription.dispose(); heartbeat.dispose(); });
    }

    private void reconstructFromDb(SseEmitter emitter, GenerationJob job) {
        List<JokeCandidate> candidates = candidateRepository.findByGenerationIdOrderById(
                job.getGenerationId());

        // Build a map from candidateId → resultId for this generation so that historical
        // reconnects also carry resultId. Generations predating T-094 have no rows in
        // generation_result and will produce null resultIds (not rateable).
        Map<Long, String> resultIdByCandidateId = generationResultService
                .findByGenerationId(job.getGenerationId())
                .stream()
                .collect(Collectors.toMap(
                        GenerationResult::getCandidateId,
                        r -> r.getId().toString(),
                        (a, b) -> a));  // keep first if position conflict

        for (JokeCandidate c : candidates) {
            String resultId = resultIdByCandidateId.get(c.getId());
            sendProposalToClient(emitter, c.getPunchline(), c.getId(), resultId);
        }
        if (job.getStatus() == GenerationJobStatus.FAILED) {
            String errorType = job.getErrorType() != null ? job.getErrorType() : "error";
            try {
                emitter.send(SseEmitter.event()
                        .name("error")
                        .data(new AlternateEndingErrorEvent(errorType, errorType),
                                MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException ignored) {
            }
        } else if (job.getStatus() == GenerationJobStatus.COMPLETED) {
            String rankerOutcome = generationTelemetryRepository
                    .findByGenerationId(job.getGenerationId())
                    .map(GenerationTelemetry::getRankerOutcome)
                    .orElse(null);
            sendDone(emitter, rankerOutcome);
        }
        emitter.complete();
    }

    // -------------------------------------------------------------------------
    // Shared utilities
    // -------------------------------------------------------------------------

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

    private static void sendProposalToClient(SseEmitter emitter, String text,
                                              Long candidateId, String resultId) {
        try {
            emitter.send(SseEmitter.event()
                    .name("proposal")
                    .data(new AlternateEndingProposalEvent(text, candidateId, resultId),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected.
        }
    }

    private static void sendStage(SseEmitter emitter, String stageName) {
        try {
            emitter.send(SseEmitter.event()
                    .name("stage")
                    .data(new AlternateEndingStageEvent(stageName), MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected.
        }
    }

    private static void sendDone(SseEmitter emitter, String rankerOutcome) {
        try {
            emitter.send(SseEmitter.event()
                    .name("done")
                    .data(java.util.Map.of("rankerOutcome", rankerOutcome != null ? rankerOutcome : ""),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected.
        }
    }

    private static void sendHeartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            // Emitter already completed or client disconnected.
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
        } finally {
            emitter.complete();
        }
    }

    private void recordTelemetry(String generationId, String writerModel, String ownerUserId,
                                  int count, Instant startTime, String errorType,
                                  GenerationEvent.SelectionMetadata selectionMetadata) {
        long durationMs = Duration.between(startTime, Instant.now()).toMillis();
        int relaxedLimitCount = selectionMetadata != null ? selectionMetadata.relaxedLimitCount() : 0;
        String returnedMechanisms = selectionMetadata != null ? selectionMetadata.returnedMechanisms() : null;
        String rankerOutcome = selectionMetadata != null ? selectionMetadata.rankerOutcome() : null;
        int rankerPoolCount = selectionMetadata != null ? selectionMetadata.rankerPoolCount() : 0;
        generationTelemetryService.record(generationId, writerModel,
                pipelineProperties.analyzerEnabled(), pipelineProperties.criticEnabled(),
                pipelineProperties.doctorEnabled(), count, durationMs, errorType, ownerUserId,
                relaxedLimitCount, returnedMechanisms, rankerOutcome, rankerPoolCount);
    }
}
