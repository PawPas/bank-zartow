package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * Unit tests for the deterministic mock source. No Spring, no API key, no
 * network: the stream is built purely from the request.
 */
class MockAlternateEndingsGeneratorTest {

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Wprowadzenie", "Oryginalna puenta");
    private static final Duration INTERVAL = Duration.ofMillis(150);

    private static GenerationEvent.EndingProposed ep(int index) {
        return new GenerationEvent.EndingProposed(new AlternateEnding(
                "Wariant %d dla puenty: %s".formatted(index, REQUEST.originalEnding())));
    }

    @Test
    void emitsTwoStageSignalsBeforeProposals() {
        MockAlternateEndingsGenerator mock = new MockAlternateEndingsGenerator(3, INTERVAL);

        StepVerifier.withVirtualTime(() -> mock.generate(REQUEST))
                // Stage signals are emitted synchronously before the first delayed proposal.
                .expectNext(new GenerationEvent.StageReached("writer"))
                .expectNext(new GenerationEvent.StageReached("critic"))
                .thenAwait(INTERVAL)
                .expectNext(ep(1))
                .thenAwait(INTERVAL)
                .expectNext(ep(2))
                .thenAwait(INTERVAL)
                .expectNext(ep(3))
                .verifyComplete();

        assertThat(mock.emittedCount()).isEqualTo(3);
        assertThat(mock.cancelled()).isFalse();
    }
}
