package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Wide-mode pipeline: Analyzer → WritersRoom (pool) → DeterministicFilter →
 * Critic (batched) → Doctor (REVISE only) → Critic2 → cap to maxCount.
 *
 * <p>Activated by {@code app.post.pipeline.mode=wide}. The classic pipeline
 * ({@link JokeOrchestrator}) remains unchanged as the default.
 *
 * <p>Reads {@code generationId} from the Reactor subscriber context (set by
 * {@link AlternateEndingSseController} before subscribing). Falls back to
 * {@code "unknown"} when the context key is absent (e.g. in unit tests that
 * don't wire the SSE layer).
 *
 * <p>Critic batching: the pool can hold up to 48 candidates. Sending all 48
 * to a single Critic call risks hitting {@link CriticRole#MAX_TOKENS}
 * (known incident). Candidates are split into batches of
 * {@link #WIDE_CRITIC_BATCH_SIZE} and evaluated with bounded concurrency.
 *
 * <p>Result is capped to {@code maxCount} (from {@link AlternateEndingsProperties})
 * before emission — required because {@link AlternateEndingsService} throws
 * {@link AlternateEndingsException.LimitExceeded} when the source over-produces.
 */
class WidePipelineOrchestrator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(WidePipelineOrchestrator.class);

    static final int WIDE_CRITIC_BATCH_SIZE = 10;
    static final int WIDE_CRITIC_CONCURRENCY = 3;

    private final JokeAnalyzerRole analyzer;
    private final WritersRoomService writersRoom;
    private final GenerationCandidateRepository candidateRepository;
    private final DeterministicCandidateFilter candidateFilter;
    private final CriticRole critic;
    private final DoctorRole doctor;
    private final boolean analyzerEnabled;
    private final boolean criticEnabled;
    private final boolean doctorEnabled;
    private final int maxCount;

    WidePipelineOrchestrator(LlmPort analyzerClient,
                              WritersRoomService writersRoom,
                              GenerationCandidateRepository candidateRepository,
                              DeterministicCandidateFilter candidateFilter,
                              LlmPort criticClient,
                              LlmPort doctorClient,
                              boolean analyzerEnabled,
                              boolean criticEnabled,
                              boolean doctorEnabled,
                              int maxCount,
                              PromptLoader promptLoader) {
        Objects.requireNonNull(analyzerClient, "analyzerClient");
        Objects.requireNonNull(writersRoom, "writersRoom");
        Objects.requireNonNull(candidateRepository, "candidateRepository");
        Objects.requireNonNull(candidateFilter, "candidateFilter");
        Objects.requireNonNull(criticClient, "criticClient");
        Objects.requireNonNull(doctorClient, "doctorClient");
        Objects.requireNonNull(promptLoader, "promptLoader");
        this.analyzer = new JokeAnalyzerRole(analyzerClient, promptLoader);
        this.writersRoom = writersRoom;
        this.candidateRepository = candidateRepository;
        this.candidateFilter = candidateFilter;
        this.critic = new CriticRole(criticClient, promptLoader);
        this.doctor = new DoctorRole(doctorClient, promptLoader);
        this.analyzerEnabled = analyzerEnabled;
        this.criticEnabled = criticEnabled;
        this.doctorEnabled = doctorEnabled;
        this.maxCount = maxCount;
    }

    @Override
    public Flux<GenerationEvent> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");
        return Flux.deferContextual(ctx -> {
            String generationId = ctx.getOrDefault("generationId", "unknown");
            log.debug("WidePipelineOrchestrator: starting generation id={}", generationId);

            Mono<Optional<JokeAnalyzerRole.JokeAnalysis>> analysisMono;
            if (analyzerEnabled) {
                analysisMono = analyzer.analyze(request)
                        .map(Optional::of)
                        .onErrorResume(e -> {
                            log.debug("WidePipelineOrchestrator: analyzer failed: {}",
                                    e.getClass().getSimpleName());
                            return Mono.just(Optional.<JokeAnalyzerRole.JokeAnalysis>empty());
                        })
                        .defaultIfEmpty(Optional.empty());
            } else {
                analysisMono = Mono.just(Optional.empty());
            }

            if (analyzerEnabled) {
                return Flux.concat(
                        stageSignal("analyzer"),
                        analysisMono.flatMapMany(opt ->
                                writersRoomAndBeyond(generationId, request, opt.orElse(null))));
            } else {
                return analysisMono.flatMapMany(opt ->
                        writersRoomAndBeyond(generationId, request, opt.orElse(null)));
            }
        });
    }

    private Flux<GenerationEvent> writersRoomAndBeyond(String generationId,
                                                        AlternateEndingsRequest request,
                                                        JokeAnalyzerRole.JokeAnalysis analysis) {
        List<String> predictableEndings = analysis != null
                ? analysis.predictableEndings() : List.of();

        return Flux.concat(
                stageSignal("writer"),
                writersRoom.run(generationId, request, analysis, predictableEndings)
                           .flatMapMany(ignored ->
                                   filterAndCritic(generationId, request, analysis, predictableEndings)));
    }

    private Flux<GenerationEvent> filterAndCritic(String generationId,
                                                   AlternateEndingsRequest request,
                                                   JokeAnalyzerRole.JokeAnalysis analysis,
                                                   List<String> predictableEndings) {
        Mono<List<GenerationCandidate>> fetchMono =
                Mono.fromCallable(() -> candidateRepository.findByGenerationId(generationId))
                    .subscribeOn(Schedulers.boundedElastic());

        Mono<FilterResult> filterMono = fetchMono.flatMap(allCandidates ->
                Mono.<FilterResult>fromCallable(
                                () -> candidateFilter.filterExisting(allCandidates, predictableEndings))
                        .subscribeOn(Schedulers.boundedElastic()));

        return filterMono.flatMapMany(filterResult -> {
            List<WriterRole.WriterProposal> accepted = filterResult.candidates().stream()
                    .filter(FilteredCandidate::accepted)
                    .map(fc -> new WriterRole.WriterProposal(
                            String.valueOf(fc.candidate().getId()),
                            fc.candidate().getPunchline(),
                            fc.candidate().getTechnique(),
                            8))
                    .toList();

            if (accepted.isEmpty()) {
                return Flux.error(new JokeOrchestrator.NoUsablePunchlineException(
                        "No candidates passed deterministic filter"));
            }

            return criticAndBeyond(request, accepted, analysis);
        });
    }

    private Flux<GenerationEvent> criticAndBeyond(AlternateEndingsRequest request,
                                                   List<WriterRole.WriterProposal> proposals,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        if (!criticEnabled) {
            return Flux.fromIterable(proposals.stream()
                    .limit(maxCount)
                    .map(p -> (GenerationEvent) new GenerationEvent.EndingProposed(
                            new AlternateEnding(p.text())))
                    .toList());
        }

        return Flux.concat(
                stageSignal("critic"),
                evaluateInBatches(request, proposals, analysis)
                        .flatMapMany(allReviews ->
                                doctorAndBeyond(request,
                                        new CriticRole.CriticResponse(allReviews),
                                        proposals, analysis)));
    }

    private Mono<List<CriticRole.CriticReview>> evaluateInBatches(
            AlternateEndingsRequest request,
            List<WriterRole.WriterProposal> proposals,
            JokeAnalyzerRole.JokeAnalysis analysis) {

        List<List<WriterRole.WriterProposal>> batches = partition(proposals, WIDE_CRITIC_BATCH_SIZE);

        return Flux.fromIterable(batches)
                .flatMap(batch -> critic.evaluate(request, batch, analysis)
                                       .map(CriticRole.CriticResponse::reviews)
                                       .onErrorResume(e -> {
                                           // A single batch failing (timeout, parse error,
                                           // max_tokens) must not sink the whole wide-mode
                                           // generation — candidates from that batch are
                                           // simply excluded, other batches still count.
                                           log.debug("WidePipelineOrchestrator: Critic batch of {} failed: {}",
                                                   batch.size(), e.getClass().getSimpleName());
                                           return Mono.just(List.<CriticRole.CriticReview>of());
                                       }),
                        WIDE_CRITIC_CONCURRENCY)
                .collectList()
                .map(lists -> lists.stream().flatMap(List::stream).toList());
    }

    private Flux<GenerationEvent> doctorAndBeyond(AlternateEndingsRequest request,
                                                   CriticRole.CriticResponse cr,
                                                   List<WriterRole.WriterProposal> proposals,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        Map<String, WriterRole.WriterProposal> byId = proposals.stream()
                .collect(Collectors.toMap(WriterRole.WriterProposal::id, p -> p));

        List<CriticRole.CriticReview> criticAccepted = cr.reviews().stream()
                .filter(r -> "ACCEPT".equals(r.decision())).toList();

        if (!doctorEnabled) {
            return buildFinalFlux(criticAccepted, byId, List.of(), List.of(),
                    new CriticRole.CriticResponse(List.of()));
        }

        List<DoctorRole.ReviseItem> toRevise = cr.reviews().stream()
                .filter(r -> "REVISE".equals(r.decision()))
                .map(r -> {
                    WriterRole.WriterProposal p = byId.get(r.id());
                    return p != null ? new DoctorRole.ReviseItem(r.id(), p.text(), r) : null;
                })
                .filter(Objects::nonNull)
                .toList();

        if (toRevise.isEmpty()) {
            return buildFinalFlux(criticAccepted, byId, List.of(), List.of(),
                    new CriticRole.CriticResponse(List.of()));
        }

        return Flux.concat(
                stageSignal("doctor"),
                doctor.reviseAll(request, toRevise, analysis)
                      .onErrorResume(e -> {
                          // Doctor failing must not discard the ACCEPT candidates already
                          // gathered by Critic — fall back to no revisions; the final list
                          // still includes criticAccepted.
                          log.debug("WidePipelineOrchestrator: Doctor revision failed: {}",
                                  e.getClass().getSimpleName());
                          return Mono.just(List.<DoctorRole.DoctorResult>of());
                      })
                      .flatMapMany(doctorResults ->
                              critic2AndFinal(request, criticAccepted, byId, toRevise, doctorResults, analysis)));
    }

    private Flux<GenerationEvent> critic2AndFinal(AlternateEndingsRequest request,
                                                   List<CriticRole.CriticReview> criticAccepted,
                                                   Map<String, WriterRole.WriterProposal> byId,
                                                   List<DoctorRole.ReviseItem> toRevise,
                                                   List<DoctorRole.DoctorResult> doctorResults,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        List<WriterRole.WriterProposal> syntheticCandidates =
                buildSyntheticCandidates(toRevise, doctorResults);

        if (syntheticCandidates.isEmpty()) {
            return buildFinalFlux(criticAccepted, byId, toRevise, doctorResults,
                    new CriticRole.CriticResponse(List.of()));
        }

        return Flux.concat(
                stageSignal("critic"),
                critic.evaluate(request, syntheticCandidates, analysis)
                      .onErrorResume(e -> {
                          // Critic2 (re-review after Doctor) failing must not discard the
                          // ACCEPT candidates already gathered in the first Critic pass —
                          // fall back to an empty re-review response; buildFinalList then
                          // simply emits criticAccepted without the Doctor revisions.
                          log.debug("WidePipelineOrchestrator: Critic2 re-review failed: {}",
                                  e.getClass().getSimpleName());
                          return Mono.just(new CriticRole.CriticResponse(List.of()));
                      })
                      .flatMapMany(reReviewCr ->
                              buildFinalFlux(criticAccepted, byId, toRevise, doctorResults, reReviewCr)));
    }

    private Flux<GenerationEvent> buildFinalFlux(
            List<CriticRole.CriticReview> criticAccepted,
            Map<String, WriterRole.WriterProposal> byId,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr) {
        List<AlternateEnding> all = buildFinalList(criticAccepted, byId, toRevise, doctorResults, reReviewCr);
        List<AlternateEnding> capped = all.stream().limit(maxCount).toList();

        if (capped.isEmpty()) {
            return Flux.error(new JokeOrchestrator.NoUsablePunchlineException(
                    "No usable punchline after Critic/Doctor review"));
        }

        return Flux.fromIterable(capped.stream()
                .map(e -> (GenerationEvent) new GenerationEvent.EndingProposed(e))
                .toList());
    }

    private static List<WriterRole.WriterProposal> buildSyntheticCandidates(
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults) {
        Map<String, DoctorRole.DoctorResult> doctorById = doctorResults.stream()
                .collect(Collectors.toMap(DoctorRole.DoctorResult::id, d -> d));
        List<WriterRole.WriterProposal> candidates = new ArrayList<>();
        for (DoctorRole.ReviseItem item : toRevise) {
            DoctorRole.DoctorResult result = doctorById.get(item.proposalId());
            if (result != null && "OK".equals(result.status()) && !result.versions().isEmpty()) {
                for (DoctorRole.DoctorVersion version : result.versions()) {
                    candidates.add(new WriterRole.WriterProposal(
                            item.proposalId() + "::" + version.variant(),
                            version.text(),
                            version.variant(),
                            8));
                }
            }
        }
        return candidates;
    }

    private static List<AlternateEnding> buildFinalList(
            List<CriticRole.CriticReview> criticAccepted,
            Map<String, WriterRole.WriterProposal> byId,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr) {

        List<Map.Entry<Double, AlternateEnding>> scored = new ArrayList<>();

        for (CriticRole.CriticReview review : criticAccepted) {
            WriterRole.WriterProposal p = byId.get(review.id());
            if (p != null) {
                scored.add(Map.entry(review.composite(), new AlternateEnding(p.text())));
            }
        }

        Map<String, DoctorRole.DoctorResult> doctorById = doctorResults.stream()
                .collect(Collectors.toMap(DoctorRole.DoctorResult::id, d -> d));
        Map<String, CriticRole.CriticReview> reReviewById = reReviewCr.reviews().stream()
                .collect(Collectors.toMap(CriticRole.CriticReview::id, r -> r));

        for (DoctorRole.ReviseItem item : toRevise) {
            DoctorRole.DoctorResult result = doctorById.get(item.proposalId());
            if (result == null || !"OK".equals(result.status()) || result.versions().isEmpty()) {
                continue;
            }
            String prefix = item.proposalId() + "::";
            result.versions().stream()
                    .filter(v -> {
                        CriticRole.CriticReview r = reReviewById.get(prefix + v.variant());
                        return r != null && !"REJECT".equals(r.decision());
                    })
                    .max(Comparator.comparingDouble(v -> {
                        CriticRole.CriticReview r = reReviewById.get(prefix + v.variant());
                        return r != null ? r.composite() : 0.0;
                    }))
                    .ifPresent(bestVersion -> {
                        CriticRole.CriticReview bestReview = reReviewById.get(prefix + bestVersion.variant());
                        if (bestReview != null) {
                            scored.add(Map.entry(bestReview.composite(),
                                    new AlternateEnding(bestVersion.text())));
                        }
                    });
        }

        scored.sort((a, b) -> Double.compare(b.getKey(), a.getKey()));
        return scored.stream().map(Map.Entry::getValue).toList();
    }

    private static Flux<GenerationEvent> stageSignal(String name) {
        return Flux.just(new GenerationEvent.StageReached(name));
    }

    private static <T> List<List<T>> partition(List<T> list, int batchSize) {
        List<List<T>> result = new ArrayList<>();
        for (int i = 0; i < list.size(); i += batchSize) {
            result.add(list.subList(i, Math.min(i + batchSize, list.size())));
        }
        return result;
    }
}
