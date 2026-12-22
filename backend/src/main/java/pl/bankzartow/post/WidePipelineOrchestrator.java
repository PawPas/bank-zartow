package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
 *
 * <p>Mechanism diversity: the final selection applies a per-mechanism slot limit
 * ({@code maxPerMechanism}). After the first pass, if fewer than {@code maxCount}
 * candidates were selected, the remaining slots are filled from the skip list
 * regardless of mechanism (relaxed-limit pass).
 */
class WidePipelineOrchestrator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(WidePipelineOrchestrator.class);

    static final int WIDE_CRITIC_BATCH_SIZE = 10;
    static final int WIDE_CRITIC_CONCURRENCY = 3;

    private final JokeAnalyzerRole analyzer;
    private final WritersRoomService writersRoom;
    private final GenerationCandidateRepository candidateRepository;
    private final DeterministicCandidateFilter candidateFilter;
    private final GenerationCandidateService generationCandidateService;
    private final CriticRole critic;
    private final DoctorRole doctor;
    private final RankerRole ranker;
    private final boolean analyzerEnabled;
    private final boolean criticEnabled;
    private final boolean doctorEnabled;
    private final boolean rankerEnabled;
    private final int maxCount;
    private final int maxPerMechanism;
    private final int maxPerFirstWord;
    private final int rankerTopSize;
    private final int rankerPoolSize;
    private final String criticModelName;

    WidePipelineOrchestrator(LlmPort analyzerClient,
                              WritersRoomService writersRoom,
                              GenerationCandidateRepository candidateRepository,
                              DeterministicCandidateFilter candidateFilter,
                              GenerationCandidateService generationCandidateService,
                              LlmPort criticClient,
                              LlmPort doctorClient,
                              boolean analyzerEnabled,
                              boolean criticEnabled,
                              boolean doctorEnabled,
                              int maxCount,
                              int maxPerMechanism,
                              PromptLoader promptLoader) {
        this(analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                analyzerEnabled, criticEnabled, doctorEnabled,
                maxCount, maxPerMechanism, Integer.MAX_VALUE, null, false, 10, 48, promptLoader);
    }

    WidePipelineOrchestrator(LlmPort analyzerClient,
                              WritersRoomService writersRoom,
                              GenerationCandidateRepository candidateRepository,
                              DeterministicCandidateFilter candidateFilter,
                              GenerationCandidateService generationCandidateService,
                              LlmPort criticClient,
                              LlmPort doctorClient,
                              boolean analyzerEnabled,
                              boolean criticEnabled,
                              boolean doctorEnabled,
                              int maxCount,
                              int maxPerMechanism,
                              int maxPerFirstWord,
                              PromptLoader promptLoader) {
        this(analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                analyzerEnabled, criticEnabled, doctorEnabled,
                maxCount, maxPerMechanism, maxPerFirstWord, null, false, 10, 48, promptLoader);
    }

    WidePipelineOrchestrator(LlmPort analyzerClient,
                              WritersRoomService writersRoom,
                              GenerationCandidateRepository candidateRepository,
                              DeterministicCandidateFilter candidateFilter,
                              GenerationCandidateService generationCandidateService,
                              LlmPort criticClient,
                              LlmPort doctorClient,
                              boolean analyzerEnabled,
                              boolean criticEnabled,
                              boolean doctorEnabled,
                              int maxCount,
                              int maxPerMechanism,
                              int maxPerFirstWord,
                              LlmPort rankerClient,
                              boolean rankerEnabled,
                              int rankerTopSize,
                              int rankerPoolSize,
                              PromptLoader promptLoader) {
        Objects.requireNonNull(analyzerClient, "analyzerClient");
        Objects.requireNonNull(writersRoom, "writersRoom");
        Objects.requireNonNull(candidateRepository, "candidateRepository");
        Objects.requireNonNull(candidateFilter, "candidateFilter");
        Objects.requireNonNull(generationCandidateService, "generationCandidateService");
        Objects.requireNonNull(criticClient, "criticClient");
        Objects.requireNonNull(doctorClient, "doctorClient");
        Objects.requireNonNull(promptLoader, "promptLoader");
        this.analyzer = new JokeAnalyzerRole(analyzerClient, promptLoader);
        this.writersRoom = writersRoom;
        this.candidateRepository = candidateRepository;
        this.candidateFilter = candidateFilter;
        this.generationCandidateService = generationCandidateService;
        this.critic = new CriticRole(criticClient, promptLoader);
        this.doctor = new DoctorRole(doctorClient, promptLoader);
        this.ranker = rankerClient != null ? new RankerRole(rankerClient, promptLoader) : null;
        this.analyzerEnabled = analyzerEnabled;
        this.criticEnabled = criticEnabled;
        this.doctorEnabled = doctorEnabled;
        this.rankerEnabled = rankerEnabled;
        this.maxCount = maxCount;
        this.maxPerMechanism = maxPerMechanism;
        this.maxPerFirstWord = maxPerFirstWord;
        this.rankerTopSize = rankerTopSize;
        this.rankerPoolSize = rankerPoolSize;
        this.criticModelName = criticClient.modelName();
    }

    @Override
    public String criticModelName() {
        return criticModelName;
    }

    @Override
    public String criticPromptVersion() {
        return critic.promptVersion();
    }

    @Override
    public Flux<GenerationEvent> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");
        return Flux.deferContextual(ctx -> {
            String generationId = ctx.getOrDefault("generationId", "unknown");
            log.debug("WidePipelineOrchestrator: starting generation id={}", generationId);

            Mono<java.util.Optional<JokeAnalyzerRole.JokeAnalysis>> analysisMono;
            if (analyzerEnabled) {
                analysisMono = analyzer.analyze(request)
                        .map(java.util.Optional::of)
                        .onErrorResume(e -> {
                            log.debug("WidePipelineOrchestrator: analyzer failed: {}",
                                    e.getClass().getSimpleName());
                            return Mono.just(java.util.Optional.<JokeAnalyzerRole.JokeAnalysis>empty());
                        })
                        .defaultIfEmpty(java.util.Optional.empty());
            } else {
                analysisMono = Mono.just(java.util.Optional.empty());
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
                Mono.fromCallable(() -> candidateRepository.findByGenerationIdOrderByIdAsc(generationId))
                    .subscribeOn(Schedulers.boundedElastic());

        Mono<FilterResult> filterMono = fetchMono.flatMap(allCandidates ->
                Mono.<FilterResult>fromCallable(
                                () -> candidateFilter.filterExisting(allCandidates, predictableEndings, request.intro()))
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
            // Route entire pool through the ranker path; all proposals are "no-review".
            return buildFinalFlux(request, List.of(), Map.of(), List.of(), List.of(),
                    new CriticRole.CriticResponse(List.of()), proposals, List.of());
        }

        return Flux.concat(
                stageSignal("critic"),
                evaluateInBatches(request, proposals, analysis)
                        .flatMap(allReviews ->
                                persistScores(allReviews).thenReturn(allReviews))
                        .flatMapMany(allReviews -> {
                            Set<String> reviewedIds = new HashSet<>();
                            for (CriticRole.CriticReview r : allReviews) {
                                reviewedIds.add(r.id());
                            }
                            List<WriterRole.WriterProposal> noReviewProposals = proposals.stream()
                                    .filter(p -> !reviewedIds.contains(p.id()))
                                    .toList();
                            return doctorAndBeyond(request,
                                    new CriticRole.CriticResponse(allReviews),
                                    proposals, analysis, noReviewProposals);
                        }));
    }

    private Mono<Void> persistScores(List<CriticRole.CriticReview> reviews) {
        return Mono.<Void>fromRunnable(() -> {
            for (CriticRole.CriticReview review : reviews) {
                try {
                    Long candidateId = Long.parseLong(review.id());
                    generationCandidateService.updateCompositeScore(candidateId, review.composite());
                } catch (Exception e) {
                    log.warn("WidePipelineOrchestrator: failed to persist composite score for id={}: {}",
                            review.id(), e.getClass().getSimpleName());
                }
            }
        }).subscribeOn(Schedulers.boundedElastic());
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
                                                   JokeAnalyzerRole.JokeAnalysis analysis,
                                                   List<WriterRole.WriterProposal> noReviewProposals) {
        Map<String, WriterRole.WriterProposal> byId = proposals.stream()
                .collect(Collectors.toMap(WriterRole.WriterProposal::id, p -> p));

        List<CriticRole.CriticReview> criticAccepted = cr.reviews().stream()
                .filter(r -> "ACCEPT".equals(r.decision())).toList();

        List<CriticRole.CriticReview> criticRejected = cr.reviews().stream()
                .filter(r -> "REJECT".equals(r.decision())).toList();

        if (!doctorEnabled) {
            return buildFinalFlux(request, criticAccepted, byId, List.of(), List.of(),
                    new CriticRole.CriticResponse(List.of()), noReviewProposals, criticRejected);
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
            return buildFinalFlux(request, criticAccepted, byId, List.of(), List.of(),
                    new CriticRole.CriticResponse(List.of()), noReviewProposals, criticRejected);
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
                              critic2AndFinal(request, criticAccepted, byId, toRevise,
                                      doctorResults, analysis, noReviewProposals, criticRejected)));
    }

    private Flux<GenerationEvent> critic2AndFinal(AlternateEndingsRequest request,
                                                   List<CriticRole.CriticReview> criticAccepted,
                                                   Map<String, WriterRole.WriterProposal> byId,
                                                   List<DoctorRole.ReviseItem> toRevise,
                                                   List<DoctorRole.DoctorResult> doctorResults,
                                                   JokeAnalyzerRole.JokeAnalysis analysis,
                                                   List<WriterRole.WriterProposal> noReviewProposals,
                                                   List<CriticRole.CriticReview> criticRejected) {
        List<WriterRole.WriterProposal> syntheticCandidates =
                buildSyntheticCandidates(toRevise, doctorResults, byId);

        if (syntheticCandidates.isEmpty()) {
            return buildFinalFlux(request, criticAccepted, byId, toRevise, doctorResults,
                    new CriticRole.CriticResponse(List.of()), noReviewProposals, criticRejected);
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
                              buildFinalFlux(request, criticAccepted, byId, toRevise, doctorResults,
                                      reReviewCr, noReviewProposals, criticRejected)));
    }

    private Flux<GenerationEvent> buildFinalFlux(
            AlternateEndingsRequest request,
            List<CriticRole.CriticReview> criticAccepted,
            Map<String, WriterRole.WriterProposal> byId,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr,
            List<WriterRole.WriterProposal> noReviewProposals,
            List<CriticRole.CriticReview> criticRejected) {

        return Flux.deferContextual(ctx -> {
            String generationId = ctx.getOrDefault("generationId", "unknown");

            List<ScoredCandidate> allScored =
                    buildScoredList(criticAccepted, byId, toRevise, doctorResults, reReviewCr, noReviewProposals, criticRejected);

            if (!rankerEnabled || ranker == null || allScored.size() <= 1) {
                return emitFinalEvents(allScored, RankerExecutionOutcome.SKIPPED, allScored.size());
            }

            // Tier-based pool trimming: tier 0 (ACCEPT/Doctor) stays longest,
            // tier 1 (REVISE originals) drops next, tier 2 (no-review) drops next,
            // tier 3 (REJECT Critic) drops first.
            List<ScoredCandidate> pool = allScored.size() > rankerPoolSize
                    ? allScored.stream()
                            .sorted((a, b) -> {
                                int t = Integer.compare(a.tier(), b.tier());
                                if (t != 0) return t;
                                return Double.compare(b.composite(), a.composite());
                            })
                            .limit(rankerPoolSize)
                            .collect(Collectors.toList())
                    : new ArrayList<>(allScored);

            List<WriterRole.WriterProposal> rankerCandidates = new ArrayList<>();
            for (int i = 0; i < pool.size(); i++) {
                ScoredCandidate sc = pool.get(i);
                rankerCandidates.add(new WriterRole.WriterProposal(
                        String.valueOf(i), sc.ending().text(), sc.mechanism(), 0));
            }

            int poolSize = pool.size();
            return Flux.concat(
                    stageSignal("ranker"),
                    ranker.rank(request, rankerCandidates, rankerTopSize)
                            .flatMap(result ->
                                    persistRankerScores(pool, result)
                                            .thenReturn(result)
                                            .onErrorResume(e -> {
                                                log.warn("WidePipelineOrchestrator: Failed to persist ranker scores: {}",
                                                        e.getClass().getSimpleName());
                                                return Mono.just(result);
                                            }))
                            .map(Optional::of)
                            .onErrorResume(e -> {
                                log.warn("WidePipelineOrchestrator: Ranker failed: generationId={}, error={}",
                                        generationId, e.getClass().getSimpleName());
                                return Mono.just(Optional.<RankerRole.RankingResult>empty());
                            })
                            .flatMapMany(maybeResult -> {
                                if (maybeResult.isEmpty()) {
                                    return emitFinalEvents(allScored, RankerExecutionOutcome.FALLBACK_ERROR, poolSize);
                                }
                                RankerRole.RankingResult result = maybeResult.get();
                                if (result.ranking().isEmpty()) {
                                    log.warn("WidePipelineOrchestrator: Ranker returned empty ranking: generationId={}",
                                            generationId);
                                    List<ScoredCandidate> scoredWithData = applyRankerScores(
                                            allScored, pool, List.of(), result.scores());
                                    return emitFinalEvents(scoredWithData, RankerExecutionOutcome.FALLBACK_EMPTY, poolSize);
                                }
                                List<ScoredCandidate> scored = applyRankerScores(
                                        allScored, pool, result.ranking(), result.scores());
                                return emitFinalEvents(scored, RankerExecutionOutcome.APPLIED, poolSize);
                            }));
        });
    }

    private Mono<Void> persistRankerScores(List<ScoredCandidate> pool,
                                            RankerRole.RankingResult rankingResult) {
        return Mono.<Void>fromRunnable(() -> {
            Map<String, Integer> scores = rankingResult.scores();
            List<String> ranking = rankingResult.ranking();

            // Build 1-based position map: pool index (as String) → position
            Map<String, Integer> poolIndexToPosition = new HashMap<>();
            for (int pos = 0; pos < ranking.size(); pos++) {
                poolIndexToPosition.put(ranking.get(pos), pos + 1);
            }

            for (int i = 0; i < pool.size(); i++) {
                ScoredCandidate sc = pool.get(i);
                String candidateDbId = sc.candidateDbId();
                if (candidateDbId == null) continue;
                try {
                    Long id = Long.parseLong(candidateDbId);
                    String poolIdx = String.valueOf(i);
                    Integer rankerScore = scores.get(poolIdx);
                    Integer rankerPosition = poolIndexToPosition.get(poolIdx);
                    generationCandidateService.updateRankerScore(id, rankerScore, rankerPosition);
                } catch (NumberFormatException e) {
                    // Doctor version id (e.g. "5::A") — no generation_candidate row
                } catch (Exception e) {
                    log.warn("WidePipelineOrchestrator: failed to persist ranker score for candidateDbId={}: {}",
                            candidateDbId, e.getClass().getSimpleName());
                }
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Flux<GenerationEvent> emitFinalEvents(List<ScoredCandidate> allScored,
                                                   RankerExecutionOutcome outcome,
                                                   int rankerPoolCount) {
        FinalSelection selection = applyMechanismLimit(allScored, maxPerMechanism, maxCount, maxPerFirstWord);
        List<ScoredCandidate> selected = selection.selected();

        if (selected.isEmpty()) {
            return Flux.error(new JokeOrchestrator.NoUsablePunchlineException(
                    "No usable punchline after Critic/Doctor review"));
        }

        String returnedMechanisms = selected.stream()
                .map(ScoredCandidate::mechanism)
                .collect(Collectors.joining(","));

        List<GenerationEvent> events = new ArrayList<>();
        events.add(new GenerationEvent.SelectionMetadata(
                selection.relaxedCount(), returnedMechanisms, outcome.name(), rankerPoolCount));
        for (ScoredCandidate c : selected) {
            events.add(new GenerationEvent.EndingProposed(c.ending()));
        }
        return Flux.fromIterable(events);
    }

    static List<ScoredCandidate> applyRankerScores(List<ScoredCandidate> allScored,
                                                    List<ScoredCandidate> pool,
                                                    List<String> rankerIds) {
        return applyRankerScores(allScored, pool, rankerIds, Map.of());
    }

    static List<ScoredCandidate> applyRankerScores(List<ScoredCandidate> allScored,
                                                    List<ScoredCandidate> pool,
                                                    List<String> rankerIds,
                                                    Map<String, Integer> rankerScores) {
        Map<Integer, Integer> poolIndexToPos = new LinkedHashMap<>();
        for (int pos = 0; pos < rankerIds.size(); pos++) {
            try {
                int poolIndex = Integer.parseInt(rankerIds.get(pos));
                if (poolIndex >= 0 && poolIndex < pool.size() && !poolIndexToPos.containsKey(poolIndex)) {
                    poolIndexToPos.put(poolIndex, pos);
                }
            } catch (NumberFormatException ignored) {}
        }

        // Build ranker score map: pool index → score
        Map<Integer, Integer> poolIndexToScore = new HashMap<>();
        for (Map.Entry<String, Integer> e : rankerScores.entrySet()) {
            try {
                int idx = Integer.parseInt(e.getKey());
                if (idx >= 0 && idx < pool.size()) {
                    poolIndexToScore.put(idx, e.getValue());
                }
            } catch (NumberFormatException ignored) {}
        }

        IdentityHashMap<ScoredCandidate, Integer> scToPoolIndex = new IdentityHashMap<>();
        for (int i = 0; i < pool.size(); i++) {
            scToPoolIndex.put(pool.get(i), i);
        }

        List<ScoredCandidate> result = new ArrayList<>(allScored.size());
        for (ScoredCandidate sc : allScored) {
            Integer poolIdx = scToPoolIndex.get(sc);
            if (poolIdx != null) {
                Integer rankedPos = poolIndexToPos.get(poolIdx);
                Integer rankerScore = poolIndexToScore.get(poolIdx);
                Integer rankerPosition = rankedPos != null ? rankedPos + 1 : null; // 1-based
                AlternateEnding newEnding = new AlternateEnding(
                        sc.ending().text(), sc.ending().compositeScore(),
                        rankerScore, rankerPosition);
                if (rankedPos != null) {
                    result.add(new ScoredCandidate(1000.0 - rankedPos, newEnding,
                            sc.mechanism(), sc.tier(), sc.candidateDbId()));
                    continue;
                } else {
                    result.add(new ScoredCandidate(sc.composite(), newEnding,
                            sc.mechanism(), sc.tier(), sc.candidateDbId()));
                    continue;
                }
            }
            result.add(sc);
        }
        return result;
    }

    private static List<WriterRole.WriterProposal> buildSyntheticCandidates(
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            Map<String, WriterRole.WriterProposal> byId) {
        Map<String, DoctorRole.DoctorResult> doctorById = doctorResults.stream()
                .collect(Collectors.toMap(DoctorRole.DoctorResult::id, d -> d));
        List<WriterRole.WriterProposal> candidates = new ArrayList<>();
        for (DoctorRole.ReviseItem item : toRevise) {
            DoctorRole.DoctorResult result = doctorById.get(item.proposalId());
            if (result != null && "OK".equals(result.status()) && !result.versions().isEmpty()) {
                WriterRole.WriterProposal original = byId.get(item.proposalId());
                String mechanism = original != null ? original.technique() : "";
                for (DoctorRole.DoctorVersion version : result.versions()) {
                    candidates.add(new WriterRole.WriterProposal(
                            item.proposalId() + "::" + version.variant(),
                            version.text(),
                            mechanism,
                            8));
                }
            }
        }
        return candidates;
    }

    private static List<ScoredCandidate> buildScoredList(
            List<CriticRole.CriticReview> criticAccepted,
            Map<String, WriterRole.WriterProposal> byId,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr,
            List<WriterRole.WriterProposal> noReviewProposals,
            List<CriticRole.CriticReview> criticRejected) {

        List<ScoredCandidate> scored = new ArrayList<>();

        // Tier 0: ACCEPT candidates
        for (CriticRole.CriticReview review : criticAccepted) {
            WriterRole.WriterProposal p = byId.get(review.id());
            if (p != null) {
                scored.add(new ScoredCandidate(review.composite(),
                        new AlternateEnding(p.text(), review.composite()), p.technique(), 0,
                        review.id()));
            }
        }

        Map<String, DoctorRole.DoctorResult> doctorById = doctorResults.stream()
                .collect(Collectors.toMap(DoctorRole.DoctorResult::id, d -> d));
        Map<String, CriticRole.CriticReview> reReviewById = reReviewCr.reviews().stream()
                .collect(Collectors.toMap(CriticRole.CriticReview::id, r -> r));

        for (DoctorRole.ReviseItem item : toRevise) {
            WriterRole.WriterProposal original = byId.get(item.proposalId());
            String mechanism = original != null ? original.technique() : "";

            // Tier 1: REVISE original — always included, ranked below ACCEPT/Doctor
            scored.add(new ScoredCandidate(item.review().composite(),
                    new AlternateEnding(item.proposalText(), item.review().composite()),
                    mechanism, 1, item.proposalId()));

            // Tier 0: Best Doctor version if available and not REJECT in Critic2
            // Doctor versions do NOT have their own GenerationCandidate row (candidateDbId=null).
            DoctorRole.DoctorResult result = doctorById.get(item.proposalId());
            if (result != null && "OK".equals(result.status()) && !result.versions().isEmpty()) {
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
                                scored.add(new ScoredCandidate(bestReview.composite(),
                                        new AlternateEnding(bestVersion.text(), bestReview.composite()),
                                        mechanism, 0, null));
                            }
                        });
            }
        }

        // Tier 2: no-review candidates (failed Critic batch or critic-disabled); composite=0.0,
        // compositeScore stays null so the hidden AI score remains empty in the UI.
        for (WriterRole.WriterProposal p : noReviewProposals) {
            scored.add(new ScoredCandidate(0.0, new AlternateEnding(p.text()), p.technique(), 2,
                    p.id()));
        }

        // Tier 3: REJECT candidates from Critic — lowest pool-trimming priority (dropped before
        // no-review/tier-2 when pool is capped). They carry the composite from Critic's first pass.
        for (CriticRole.CriticReview review : criticRejected) {
            WriterRole.WriterProposal p = byId.get(review.id());
            if (p != null) {
                scored.add(new ScoredCandidate(review.composite(),
                        new AlternateEnding(p.text(), review.composite()), p.technique(), 3,
                        review.id()));
            }
        }

        return scored;
    }

    /**
     * Applies per-mechanism slot limit to a scored list.
     * Delegates to the 4-argument overload with no first-word constraint (backward-compatible).
     *
     * <p>Pass 1: iterate sorted-desc, pick candidates whose mechanism has remaining slots.
     * Pass 2 (relaxed): if still below {@code maxCount}, fill from skipped list in score order.
     * Final result is re-sorted descending by composite.
     */
    static FinalSelection applyMechanismLimit(List<ScoredCandidate> candidates,
                                               int maxPerMechanism,
                                               int maxCount) {
        return applyMechanismLimit(candidates, maxPerMechanism, maxCount, Integer.MAX_VALUE);
    }

    /**
     * Applies per-mechanism slot limit AND per-first-word slot limit to a scored list.
     *
     * <p>Pass 1: iterate sorted-desc, pick candidates satisfying both the mechanism limit and
     * the first-word limit. Pass 2 (relaxed): fill to {@code maxCount} from the skip list —
     * mechanism limit is relaxed but first-word limit is always enforced.
     * Final result is re-sorted descending by composite.
     */
    static FinalSelection applyMechanismLimit(List<ScoredCandidate> candidates,
                                               int maxPerMechanism,
                                               int maxCount,
                                               int maxPerFirstWord) {
        List<ScoredCandidate> sorted = candidates.stream()
                .sorted(Comparator.comparingDouble(ScoredCandidate::composite).reversed())
                .collect(Collectors.toList());

        Map<String, Integer> slotsUsed = new HashMap<>();
        Map<String, Integer> firstWordUsed = new HashMap<>();
        List<ScoredCandidate> picked = new ArrayList<>();
        List<ScoredCandidate> skipped = new ArrayList<>();

        for (ScoredCandidate c : sorted) {
            if (picked.size() >= maxCount) {
                skipped.add(c);
                continue;
            }
            int mechUsed = slotsUsed.getOrDefault(c.mechanism(), 0);
            String fw = firstWord(c.ending().text());
            int fwUsed = firstWordUsed.getOrDefault(fw, 0);
            if (mechUsed < maxPerMechanism && fwUsed < maxPerFirstWord) {
                picked.add(c);
                slotsUsed.put(c.mechanism(), mechUsed + 1);
                firstWordUsed.put(fw, fwUsed + 1);
            } else {
                skipped.add(c);
            }
        }

        int relaxedCount = 0;
        for (ScoredCandidate c : skipped) {
            if (picked.size() >= maxCount) break;
            String fw = firstWord(c.ending().text());
            int fwUsed = firstWordUsed.getOrDefault(fw, 0);
            if (fwUsed < maxPerFirstWord) {
                picked.add(c);
                firstWordUsed.put(fw, fwUsed + 1);
                relaxedCount++;
            }
        }

        picked.sort(Comparator.comparingDouble(ScoredCandidate::composite).reversed());
        return new FinalSelection(List.copyOf(picked), relaxedCount);
    }

    private static String firstWord(String text) {
        return DeterministicCandidateFilter.openingKey(text, 1);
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

    record ScoredCandidate(double composite, AlternateEnding ending, String mechanism, int tier,
                           String candidateDbId) {
        ScoredCandidate(double composite, AlternateEnding ending, String mechanism, int tier) {
            this(composite, ending, mechanism, tier, null);
        }
    }
    record FinalSelection(List<ScoredCandidate> selected, int relaxedCount) {}

    enum RankerExecutionOutcome {
        APPLIED, FALLBACK_ERROR, FALLBACK_EMPTY, SKIPPED
    }
}
