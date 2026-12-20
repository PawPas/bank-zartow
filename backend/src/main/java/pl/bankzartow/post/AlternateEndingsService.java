package pl.bankzartow.post;

import java.time.Duration;
import java.util.Objects;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Provider-neutral core of the alternate-endings feature. It wraps any
 * {@link AlternateEndingsGenerator} source (the mock today, a real adapter later)
 * and applies the shared generation rules; the source itself stays a dumb stream
 * producer.
 *
 * <p>Rules, in stream order:
 * <ul>
 *   <li><b>Source-error mapping.</b> Any non-domain error from the source is
 *       mapped to {@link AlternateEndingsException.SourceFailed}. There is no
 *       {@code onErrorResume}, retry or alternate source: a failure ends the
 *       stream, it never switches to another (paid) provider.</li>
 *   <li><b>Length limit.</b> A proposal longer than {@code maxLength} ends the
 *       stream with {@link AlternateEndingsException.ProposalTooLong}. The
 *       oversized proposal is never emitted trimmed or truncated. Length is
 *       measured in Unicode code points (so a proposal of three emoji counts as
 *       three characters, not six UTF-16 units), making the limit independent of
 *       surrogate-pair encoding.</li>
 *   <li><b>Count limit.</b> The first {@code maxCount} proposals pass through;
 *       if the source tries to emit one more, the stream ends with
 *       {@link AlternateEndingsException.LimitExceeded}. The stream is not
 *       silently completed (truncated) at {@code maxCount}: exceeding the limit
 *       is an explicit error so the caller can tell the source over-produced.</li>
 *   <li><b>Total timeout.</b> Measured from subscription over the whole stream,
 *       not as a per-item inactivity gap. If generation has not completed within
 *       {@code timeout}, the stream ends with
 *       {@link AlternateEndingsException.Timeout} rather than hanging. A stream
 *       that completes in time cancels the deadline and never sees this error.</li>
 * </ul>
 */
public class AlternateEndingsService {

    private final AlternateEndingsGenerator source;
    private final int maxCount;
    private final int maxLength;
    private final Duration timeout;

    public AlternateEndingsService(AlternateEndingsGenerator source,
                                   int maxCount,
                                   int maxLength,
                                   Duration timeout) {
        this.source = Objects.requireNonNull(source, "source");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        if (maxCount <= 0) {
            throw new IllegalArgumentException("maxCount must be positive, was " + maxCount);
        }
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxLength must be positive, was " + maxLength);
        }
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive, was " + timeout);
        }
        this.maxCount = maxCount;
        this.maxLength = maxLength;
    }

    public String writerModelName() {
        return source.writerModelName();
    }

    public String writerPromptVersion() {
        return source.writerPromptVersion();
    }

    public String criticModelName() {
        return source.criticModelName();
    }

    public String criticPromptVersion() {
        return source.criticPromptVersion();
    }

    public Flux<GenerationEvent> generate(AlternateEndingsRequest request) {
        Objects.requireNonNull(request, "request");

        // defer so that even a synchronous throw from source.generate (not just an
        // errored Flux) happens inside the reactive chain at subscription time and
        // is mapped to a domain error, instead of escaping this method directly.
        // The int[] counter lives inside the defer closure so each subscription gets
        // its own independent count. Only EndingProposed items count toward the limit;
        // StageReached signals pass through unconditionally.
        // onErrorMap is outside the defer so it also catches synchronous throws from
        // source.generate (which Flux.defer converts to an error signal before the
        // inner chain is assembled). Domain errors introduced by handle keep their type
        // because all of them extend AlternateEndingsException (the predicate is false).
        Flux<GenerationEvent> ruled = Flux.<GenerationEvent>defer(() -> {
            int[] endingCount = {0};
            return source.generate(request)
                    .handle((event, sink) -> {
                        if (event instanceof GenerationEvent.StageReached) {
                            sink.next(event);
                        } else if (event instanceof GenerationEvent.SelectionMetadata) {
                            sink.next(event);
                        } else if (event instanceof GenerationEvent.EndingProposed ep) {
                            String text = ep.ending().text();
                            int length = text.codePointCount(0, text.length());
                            if (length > maxLength) {
                                sink.error(new AlternateEndingsException.ProposalTooLong(length, maxLength));
                                return;
                            }
                            if (endingCount[0] >= maxCount) {
                                sink.error(new AlternateEndingsException.LimitExceeded(maxCount));
                                return;
                            }
                            endingCount[0]++;
                            sink.next(event);
                        }
                    });
        })
        .onErrorMap(error -> !(error instanceof AlternateEndingsException),
                AlternateEndingsException.SourceFailed::new);

        Mono<GenerationEvent> deadline = Mono.delay(timeout)
                .then(Mono.error(() -> new AlternateEndingsException.Timeout(timeout)));
        return ruled.takeUntilOther(deadline);
    }
}
