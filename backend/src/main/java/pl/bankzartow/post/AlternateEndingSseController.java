package pl.bankzartow.post;

import java.io.IOException;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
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
 * <p>This endpoint niczego nie zapisuje (writes nothing): the original joke content and
 * selected punchline are untouched. Saving a proposal is an explicit user action (T-018/T-019).
 */
@RestController
@RequestMapping("/api/jokes")
public class AlternateEndingSseController {

    private final JokeService jokeService;
    private final AlternateEndingsService alternateEndingsService;
    private final Duration heartbeatInterval;

    public AlternateEndingSseController(JokeService jokeService,
                                        AlternateEndingsService alternateEndingsService,
                                        AlternateEndingsProperties properties) {
        this.jokeService = jokeService;
        this.alternateEndingsService = alternateEndingsService;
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
     * @return SSE emitter producing {@code proposal} and {@code error} events
     */
    @GetMapping(value = "/{id}/alternate-endings/stream",
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable long id) {
        Joke joke = jokeService.get(id);
        AlternateEndingsRequest request = buildRequest(joke);

        SseEmitter emitter = new SseEmitter(0L); // timeout managed by AlternateEndingsService

        Disposable subscription = alternateEndingsService.generate(request)
                .subscribe(
                        ending -> sendProposal(emitter, ending),
                        error -> handleError(emitter, error),
                        emitter::complete);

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

    private static void sendHeartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            // Emitter already completed or client disconnected.
        }
    }

    private static void sendProposal(SseEmitter emitter, AlternateEnding ending) {
        try {
            emitter.send(SseEmitter.event()
                    .name("proposal")
                    .data(new AlternateEndingProposalEvent(ending.text()),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // Client disconnected; onCompletion fires and cancels the subscription.
        }
    }

    private static void handleError(SseEmitter emitter, Throwable error) {
        String errorType;
        if (error instanceof AlternateEndingsException.Timeout) {
            errorType = "timeout";
        } else if (error instanceof AlternateEndingsException.LimitExceeded) {
            errorType = "limitExceeded";
        } else if (error instanceof AlternateEndingsException.ProposalTooLong) {
            errorType = "proposalTooLong";
        } else if (error instanceof AlternateEndingsException.SourceFailed) {
            errorType = "sourceFailed";
        } else {
            errorType = "error";
        }
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data(new AlternateEndingErrorEvent(errorType, error.getMessage()),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ignored) {
            // Client already disconnected.
        } finally {
            emitter.complete();
        }
    }
}
