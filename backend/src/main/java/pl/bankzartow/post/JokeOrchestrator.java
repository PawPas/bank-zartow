package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Implements AlternateEndingsGenerator using a four-role pipeline:
 * Analyzer → Writer → Critic → Doctor (for REVISE proposals).
 *
 * Uses non-streaming calls (stream:false) to Anthropic API since all roles need the full
 * JSON response from each role before proceeding to the next.
 *
 * <p>Analyzer is advisory: if it fails (timeout, parse error, any error), the pipeline
 * continues with {@code analysis=null} — Writer/Critic/Doctor behave identically to
 * the pre-Analyzer version. Zero retries for Analyzer (failure → immediate fallback).
 *
 * <p>Conscious tradeoff: because each role needs the full JSON of the previous role,
 * proposals cannot be emitted incrementally as the model produces tokens the way the
 * old SSE adapter did. The whole pipeline completes and only then are the final
 * proposals emitted onto the Flux at once. This loss of token-level progressive
 * rendering is an accepted consequence of the sequential calls; the SSE contract to
 * the frontend is unchanged (it still receives a Flux of proposals).
 *
 * Replaces AnthropicAlternateEndingsGenerator as the sole implementation of
 * AlternateEndingsGenerator when app.post.anthropic.enabled=true.
 */
public class JokeOrchestrator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(JokeOrchestrator.class);

    private final JokeAnalyzerRole analyzer;
    private final WriterRole writer;
    private final CriticRole critic;
    private final DoctorRole doctor;
    private final boolean analyzerEnabled;
    private final boolean criticEnabled;
    private final boolean doctorEnabled;
    private final String writerModelName;
    private final String criticModelName;

    JokeOrchestrator(LlmPort writerClient, LlmPort criticClient, LlmPort doctorClient,
                     LlmPort analyzerClient,
                     boolean analyzerEnabled, boolean criticEnabled, boolean doctorEnabled,
                     PromptLoader promptLoader) {
        Objects.requireNonNull(writerClient, "writerClient");
        Objects.requireNonNull(criticClient, "criticClient");
        Objects.requireNonNull(doctorClient, "doctorClient");
        Objects.requireNonNull(analyzerClient, "analyzerClient");
        Objects.requireNonNull(promptLoader, "promptLoader");
        this.analyzer = new JokeAnalyzerRole(analyzerClient, promptLoader);
        this.writer = new WriterRole(writerClient, promptLoader);
        this.critic = new CriticRole(criticClient, promptLoader);
        this.doctor = new DoctorRole(doctorClient, promptLoader);
        this.analyzerEnabled = analyzerEnabled;
        this.criticEnabled = criticEnabled;
        this.doctorEnabled = doctorEnabled;
        this.writerModelName = writerClient.modelName();
        this.criticModelName = criticClient.modelName();
    }

    @Override
    public String writerModelName() {
        return writerModelName;
    }

    @Override
    public String writerPromptVersion() {
        return writer.promptVersion();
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
        log.debug("JokeOrchestrator: starting generation");

        Mono<Optional<JokeAnalyzerRole.JokeAnalysis>> analysisMono;
        if (analyzerEnabled) {
            analysisMono = analyzer.analyze(request)
                    .map(Optional::of)
                    .onErrorResume(e -> {
                        log.debug("JokeOrchestrator: analyzer failed, continuing without analysis: {}",
                                e.getClass().getSimpleName());
                        return Mono.just(Optional.<JokeAnalyzerRole.JokeAnalysis>empty());
                    })
                    .defaultIfEmpty(Optional.empty());
        } else {
            analysisMono = Mono.just(Optional.empty());
        }

        Flux<GenerationEvent> pipeline;
        if (analyzerEnabled) {
            pipeline = Flux.concat(
                    stageSignal("analyzer"),
                    analysisMono.flatMapMany(opt ->
                            writerAndBeyond(request, opt.orElse(null))));
        } else {
            pipeline = analysisMono.flatMapMany(opt ->
                    writerAndBeyond(request, opt.orElse(null)));
        }

        return pipeline
                .doOnComplete(() -> log.debug("JokeOrchestrator: generation completed"))
                .doOnError(e -> log.debug("JokeOrchestrator: generation error: {}",
                        e.getClass().getSimpleName()));
    }

    private Flux<GenerationEvent> writerAndBeyond(AlternateEndingsRequest request,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        return Flux.concat(
                stageSignal("writer"),
                writer.generate(request, analysis)
                      .flatMapMany(wr -> criticAndBeyond(request, wr, analysis)));
    }

    private Flux<GenerationEvent> criticAndBeyond(AlternateEndingsRequest request,
                                                   WriterRole.WriterResponse wr,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        if ("NO_SUITABLE_PUNCHLINE".equals(wr.status())) {
            return Flux.error(new NoUsablePunchlineException("Writer returned NO_SUITABLE_PUNCHLINE"));
        }
        if (wr.proposals().isEmpty()) {
            return Flux.error(new NoUsablePunchlineException("Writer returned no proposals"));
        }
        if (!criticEnabled) {
            // Critic disabled (testing): rank by the Writer's own selfScore
            // (highest first) instead of generation order, and cap at 3 so
            // downstream AlternateEndingsService.maxCount (default 5) is never
            // exceeded — avoids emitting a few good proposals followed by a
            // trailing LimitExceeded error event.
            return Flux.fromIterable(wr.proposals().stream()
                    .sorted(Comparator.comparingInt(WriterRole.WriterProposal::selfScore).reversed())
                    .limit(3)
                    .map(p -> (GenerationEvent) new GenerationEvent.EndingProposed(new AlternateEnding(p.text())))
                    .toList());
        }
        return Flux.concat(
                stageSignal("critic"),
                critic.evaluate(request, wr.proposals(), analysis)
                      .flatMapMany(cr -> doctorAndBeyond(request, wr, cr, analysis)));
    }

    private Flux<GenerationEvent> doctorAndBeyond(AlternateEndingsRequest request,
                                                   WriterRole.WriterResponse wr,
                                                   CriticRole.CriticResponse cr,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        Map<String, WriterRole.WriterProposal> byId = wr.proposals().stream()
                .collect(Collectors.toMap(WriterRole.WriterProposal::id, p -> p));

        List<CriticRole.CriticReview> accepted = cr.reviews().stream()
                .filter(r -> "ACCEPT".equals(r.decision())).toList();

        if (!doctorEnabled) {
            List<GenerationEvent> finalList = accepted.stream()
                    .sorted(Comparator.comparingDouble(CriticRole.CriticReview::composite).reversed())
                    .map(r -> {
                        WriterRole.WriterProposal p = byId.get(r.id());
                        return p != null ? new AlternateEnding(p.text(), r.composite()) : null;
                    })
                    .filter(Objects::nonNull)
                    .map(e -> (GenerationEvent) new GenerationEvent.EndingProposed(e))
                    .toList();
            if (finalList.isEmpty()) {
                return Flux.error(new NoUsablePunchlineException("No usable punchline after Critic review"));
            }
            return Flux.fromIterable(finalList);
        }

        List<DoctorRole.ReviseItem> toRevise = cr.reviews().stream()
                .filter(r -> "REVISE".equals(r.decision()))
                .map(r -> {
                    WriterRole.WriterProposal p = byId.get(r.id());
                    return p != null ? new DoctorRole.ReviseItem(r.id(), p.text(), r) : null;
                })
                .filter(Objects::nonNull)
                .toList();

        return Flux.concat(
                stageSignal("doctor"),
                doctor.reviseAll(request, toRevise, analysis)
                      .flatMapMany(doctorResults ->
                              critic2AndFinal(request, accepted, byId, toRevise, doctorResults, analysis)));
    }

    private Flux<GenerationEvent> critic2AndFinal(AlternateEndingsRequest request,
                                                   List<CriticRole.CriticReview> accepted,
                                                   Map<String, WriterRole.WriterProposal> byId,
                                                   List<DoctorRole.ReviseItem> toRevise,
                                                   List<DoctorRole.DoctorResult> doctorResults,
                                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        List<WriterRole.WriterProposal> syntheticCandidates =
                buildSyntheticCandidates(toRevise, doctorResults);

        if (syntheticCandidates.isEmpty()) {
            return buildFinalFlux(accepted, byId, toRevise, doctorResults,
                    new CriticRole.CriticResponse(List.of()));
        }

        return Flux.concat(
                stageSignal("critic"),
                critic.evaluate(request, syntheticCandidates, analysis)
                      .flatMapMany(reReviewCr ->
                              buildFinalFlux(accepted, byId, toRevise, doctorResults, reReviewCr)));
    }

    private Flux<GenerationEvent> buildFinalFlux(
            List<CriticRole.CriticReview> accepted,
            Map<String, WriterRole.WriterProposal> byId,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr) {
        List<AlternateEnding> endings = buildFinalList(accepted, byId, toRevise, doctorResults, reReviewCr);
        if (endings.isEmpty()) {
            return Flux.error(new NoUsablePunchlineException(
                    "No usable punchline after Critic/Doctor review"));
        }
        return Flux.fromIterable(endings.stream()
                .map(e -> (GenerationEvent) new GenerationEvent.EndingProposed(e))
                .toList());
    }

    private static Flux<GenerationEvent> stageSignal(String name) {
        return Flux.just(new GenerationEvent.StageReached(name));
    }

    /**
     * Builds synthetic WriterProposals from Doctor-improved versions so they can be
     * passed to a second Critic call. Synthetic id = proposalId + "::" + variant.
     * Only OK results with non-empty versions produce candidates.
     */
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
            List<CriticRole.CriticReview> accepted,
            Map<String, WriterRole.WriterProposal> proposalsById,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            CriticRole.CriticResponse reReviewCr) {

        List<Map.Entry<Double, AlternateEnding>> scored = new ArrayList<>();

        for (CriticRole.CriticReview review : accepted) {
            WriterRole.WriterProposal p = proposalsById.get(review.id());
            if (p != null) {
                scored.add(Map.entry(review.composite(), new AlternateEnding(p.text(), review.composite())));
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
            // Data-driven selection: pick the non-REJECTed variant with the highest fresh composite.
            // If all variants are REJECTed in the re-review, the item is excluded entirely.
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
                                    new AlternateEnding(bestVersion.text(), bestReview.composite())));
                        }
                    });
        }

        scored.sort((a, b) -> Double.compare(b.getKey(), a.getKey()));
        return scored.stream().map(Map.Entry::getValue).toList();
    }

    /**
     * Raised when the pipeline cannot produce a single usable punchline — whether the
     * Writer declared NO_SUITABLE_PUNCHLINE, returned nothing, or every proposal was
     * dropped by the Critic/Doctor. All of these map to the same failure so the stream
     * ends with an error (mapped to {@code SourceFailed} downstream) instead of silently
     * completing empty.
     */
    static final class NoUsablePunchlineException extends RuntimeException {
        NoUsablePunchlineException(String message) {
            super(message);
        }
    }
}
