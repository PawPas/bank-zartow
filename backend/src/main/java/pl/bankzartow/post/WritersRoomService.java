package pl.bankzartow.post;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.List;

/**
 * Runs multiple independent writer authors in parallel and collects their candidate
 * punchlines into {@code generation_candidate}.
 *
 * <p>Success requires at least {@code minAuthors} authors to produce at least one valid
 * proposal (D-TP-9: timeouts and errors from individual authors are not counted and do not
 * trigger fallback to another provider — each author uses only its own configured port).
 *
 * <p>The stage budget is enforced via {@code stageTimeout}: when the budget expires, the
 * stage uses whichever results have been collected so far. If those results meet the K
 * threshold the stage succeeds; otherwise it fails.
 */
class WritersRoomService {

    record AuthorSlot(LlmPort port, WriterRole.ComedyMechanism mechanism, int count) {}

    record WritersRoomResult(int successfulAuthors, int totalCandidates) {}

    static class StageFailedException extends RuntimeException {
        StageFailedException(String message) {
            super(message);
        }
    }

    private record ActiveAuthor(AuthorSlot slot, WriterRole role) {}
    private record AuthorResult(ActiveAuthor author, WriterRole.WriterResponse response) {}

    private final List<ActiveAuthor> activeAuthors;
    private final GenerationCandidateService candidateService;
    private final int minAuthors;
    private final int concurrency;
    private final Duration stageTimeout;

    WritersRoomService(List<AuthorSlot> slots,
                       PromptLoader promptLoader,
                       GenerationCandidateService candidateService,
                       int minAuthors,
                       int concurrency,
                       Duration stageTimeout) {
        this.activeAuthors = slots.stream()
                .map(s -> new ActiveAuthor(s, new WriterRole(s.port(), promptLoader)))
                .toList();
        this.candidateService = candidateService;
        this.minAuthors = minAuthors;
        this.concurrency = concurrency;
        this.stageTimeout = stageTimeout;
    }

    Mono<WritersRoomResult> run(String generationId,
                                AlternateEndingsRequest request,
                                JokeAnalyzerRole.JokeAnalysis analysis,
                                List<String> predictableEndings) {
        return Flux.fromIterable(activeAuthors)
                .flatMap(author -> callAuthor(author, request, analysis, predictableEndings),
                        concurrency)
                .takeUntilOther(Mono.delay(stageTimeout))
                .collectList()
                .flatMap(results -> validateAndSave(generationId, results));
    }

    private Mono<AuthorResult> callAuthor(ActiveAuthor author,
                                           AlternateEndingsRequest request,
                                           JokeAnalyzerRole.JokeAnalysis analysis,
                                           List<String> predictableEndings) {
        WriterRole.WriterParams params = new WriterRole.WriterParams(
                author.slot().mechanism(), author.slot().count(), predictableEndings);
        return author.role().generate(request, analysis, params)
                .map(response -> new AuthorResult(author, response))
                .onErrorResume(e -> Mono.empty());
    }

    private Mono<WritersRoomResult> validateAndSave(String generationId,
                                                     List<AuthorResult> results) {
        return Mono.fromCallable(() -> {
            long successfulAuthors = results.stream()
                    .filter(r -> !r.response().proposals().isEmpty())
                    .count();
            if (successfulAuthors < minAuthors) {
                throw new StageFailedException(
                        "Writers room stage failed: only " + successfulAuthors + "/"
                                + results.size() + " authors were useful (required >= "
                                + minAuthors + ")");
            }
            int totalCandidates = 0;
            for (AuthorResult result : results) {
                for (WriterRole.WriterProposal proposal : result.response().proposals()) {
                    candidateService.save(
                            generationId,
                            proposal.text(),
                            result.author().slot().mechanism().name(),
                            result.author().slot().port().provider(),
                            result.author().slot().port().modelName(),
                            result.author().role().promptVersion());
                    totalCandidates++;
                }
            }
            return new WritersRoomResult((int) successfulAuthors, totalCandidates);
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
