package pl.bankzartow.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Implements AlternateEndingsGenerator using a three-role pipeline:
 * Writer → Critic → Doctor (for REVISE proposals).
 *
 * Uses non-streaming calls (stream:false) to Anthropic API since we need the full
 * JSON response from each role before proceeding to the next. This differs from the
 * old AnthropicAlternateEndingsGenerator which used streaming SSE.
 *
 * <p>Conscious tradeoff: because each role needs the full JSON of the previous role,
 * proposals cannot be emitted incrementally as the model produces tokens the way the
 * old SSE adapter did. The whole pipeline (Writer→Critic→Doctor) completes and only
 * then are the final proposals emitted onto the Flux at once. This loss of token-level
 * progressive rendering is an accepted consequence of the three sequential calls; the
 * SSE contract to the frontend is unchanged (it still receives a Flux of proposals).
 *
 * Replaces AnthropicAlternateEndingsGenerator as the sole implementation of
 * AlternateEndingsGenerator when app.post.anthropic.enabled=true.
 */
public class JokeOrchestrator implements AlternateEndingsGenerator {

    private static final Logger log = LoggerFactory.getLogger(JokeOrchestrator.class);

    private final WriterRole writer;
    private final CriticRole critic;
    private final DoctorRole doctor;

    JokeOrchestrator(LlmClient client) {
        Objects.requireNonNull(client, "client");
        this.writer = new WriterRole(client);
        this.critic = new CriticRole(client);
        this.doctor = new DoctorRole(client);
    }

    @Override
    public Flux<AlternateEnding> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");
        log.debug("JokeOrchestrator: starting generation");

        return writer.generate(request)
                .flatMap(wr -> {
                    if ("NO_SUITABLE_PUNCHLINE".equals(wr.status())) {
                        return Mono.<List<AlternateEnding>>error(
                                new NoUsablePunchlineException("Writer returned NO_SUITABLE_PUNCHLINE"));
                    }
                    if (wr.proposals().isEmpty()) {
                        return Mono.<List<AlternateEnding>>error(
                                new NoUsablePunchlineException("Writer returned no proposals"));
                    }
                    return critic.evaluate(request, wr.proposals())
                            .flatMap(cr -> orchestrate(request, wr, cr));
                })
                .flatMapMany(Flux::fromIterable)
                .doOnComplete(() -> log.debug("JokeOrchestrator: generation completed"))
                .doOnError(e -> log.debug("JokeOrchestrator: generation error: {}",
                        e.getClass().getSimpleName()));
    }

    private Mono<List<AlternateEnding>> orchestrate(AlternateEndingsRequest request,
                                                     WriterRole.WriterResponse wr,
                                                     CriticRole.CriticResponse cr) {
        Map<String, WriterRole.WriterProposal> byId = wr.proposals().stream()
                .collect(Collectors.toMap(WriterRole.WriterProposal::id, p -> p));

        List<CriticRole.CriticReview> accepted = cr.reviews().stream()
                .filter(r -> "ACCEPT".equals(r.decision())).toList();

        List<DoctorRole.ReviseItem> toRevise = cr.reviews().stream()
                .filter(r -> "REVISE".equals(r.decision()))
                .map(r -> {
                    WriterRole.WriterProposal p = byId.get(r.id());
                    return p != null ? new DoctorRole.ReviseItem(r.id(), p.text(), r) : null;
                })
                .filter(Objects::nonNull)
                .toList();

        return doctor.reviseAll(request, toRevise)
                .flatMap(doctorResults -> {
                    List<AlternateEnding> finalList =
                            buildFinalList(accepted, toRevise, doctorResults, byId, cr);
                    if (finalList.isEmpty()) {
                        // Everything was REJECTed by the Critic or DISCARDed by the Doctor.
                        // Fail like NO_SUITABLE_PUNCHLINE instead of completing with an empty
                        // stream, so the UI gets an explicit error rather than silent nothing.
                        return Mono.error(new NoUsablePunchlineException(
                                "No usable punchline after Critic/Doctor review"));
                    }
                    return Mono.just(finalList);
                });
    }

    private static List<AlternateEnding> buildFinalList(
            List<CriticRole.CriticReview> accepted,
            List<DoctorRole.ReviseItem> toRevise,
            List<DoctorRole.DoctorResult> doctorResults,
            Map<String, WriterRole.WriterProposal> proposalsById,
            CriticRole.CriticResponse cr) {

        Map<String, Double> compositeById = cr.reviews().stream()
                .collect(Collectors.toMap(CriticRole.CriticReview::id, CriticRole.CriticReview::composite));

        Map<String, DoctorRole.DoctorResult> doctorById = doctorResults.stream()
                .collect(Collectors.toMap(DoctorRole.DoctorResult::id, d -> d));

        List<Map.Entry<Double, AlternateEnding>> scored = new ArrayList<>();

        for (CriticRole.CriticReview review : accepted) {
            WriterRole.WriterProposal p = proposalsById.get(review.id());
            if (p != null) {
                scored.add(Map.entry(review.composite(), new AlternateEnding(p.text())));
            }
        }

        // Doctor-improved proposals use original Critic composite as sorting proxy.
        for (DoctorRole.ReviseItem item : toRevise) {
            DoctorRole.DoctorResult result = doctorById.get(item.proposalId());
            if (result != null && "OK".equals(result.status()) && !result.versions().isEmpty()) {
                String bestText = chooseBestVersion(result.versions());
                double composite = compositeById.getOrDefault(item.proposalId(), 0.0);
                scored.add(Map.entry(composite, new AlternateEnding(bestText)));
            }
        }

        scored.sort((a, b) -> Double.compare(b.getKey(), a.getKey()));
        return scored.stream().map(Map.Entry::getValue).toList();
    }

    /**
     * Heuristic: prefer stronger_surprise for maximum comedic impact.
     * Fallback to first available version.
     */
    private static String chooseBestVersion(List<DoctorRole.DoctorVersion> versions) {
        return versions.stream()
                .filter(v -> "stronger_surprise".equals(v.variant()))
                .map(DoctorRole.DoctorVersion::text)
                .findFirst()
                .orElse(versions.get(0).text());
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
