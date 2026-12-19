package pl.bankzartow.post;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class WritersRoomServiceTest {

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");
    private static final String GENERATION_ID = "gen-test-id";

    private final PromptLoader promptLoader = new PromptLoader();
    private final GenerationCandidateService candidateService =
            mock(GenerationCandidateService.class);

    // ---- Fake port factory helpers ----

    private static LlmPort successPort(int proposalCount) {
        return fakeLlmPort("test-provider", "test-model", Mono.just(okJson(proposalCount)));
    }

    private static LlmPort successPort(int proposalCount, String provider, String model) {
        return fakeLlmPort(provider, model, Mono.just(okJson(proposalCount)));
    }

    private static LlmPort errorPort() {
        return fakeLlmPort("test-provider", "test-model",
                Mono.error(new LlmPort.LlmCallException("simulated call timeout")));
    }

    private static LlmPort neverRespondingPort() {
        return fakeLlmPort("test-provider", "test-model", Mono.never());
    }

    private static LlmPort fakeLlmPort(String provider, String model, Mono<String> response) {
        return new LlmPort() {
            @Override
            public Mono<String> call(String role, String promptVersion,
                                      String systemPrompt, String userMessage,
                                      int maxTokens, ThinkingConfig thinking) {
                return response;
            }
            @Override public String modelName() { return model; }
            @Override public String provider() { return provider; }
        };
    }

    private static WritersRoomService.AuthorSlot slot(LlmPort port) {
        return new WritersRoomService.AuthorSlot(port, WriterRole.ComedyMechanism.ABSURD, 3);
    }

    private static WritersRoomService.AuthorSlot slot(LlmPort port,
                                                       WriterRole.ComedyMechanism mechanism,
                                                       int count) {
        return new WritersRoomService.AuthorSlot(port, mechanism, count);
    }

    private WritersRoomService buildService(List<WritersRoomService.AuthorSlot> slots,
                                             int minAuthors, int concurrency,
                                             Duration stageTimeout) {
        return new WritersRoomService(slots, promptLoader, candidateService,
                minAuthors, concurrency, stageTimeout);
    }

    // ---- Proposal JSON helper ----

    private static String okJson(int count) {
        StringBuilder sb = new StringBuilder("{\"status\":\"OK\",\"proposals\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(",");
            sb.append("{\"id\":\"w").append(i + 1)
              .append("\",\"text\":\"Puenta ").append(i + 1)
              .append("\",\"technique\":\"absurd").append(i + 1)
              .append("\",\"selfScore\":8}");
        }
        sb.append("]}");
        return sb.toString();
    }

    // ---- K=2: two successes + one error (call timeout) → stage success ----

    @Test
    void twoAuthorsSucceedOneErrors_meetsK2_stageSucceeds() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(successPort(3)),
                slot(successPort(3)),
                slot(errorPort()));
        WritersRoomService service = buildService(slots, 2, 3, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .assertNext(result -> {
                    assertThat(result.successfulAuthors()).isEqualTo(2);
                    assertThat(result.totalCandidates()).isEqualTo(6);
                })
                .verifyComplete();
    }

    // ---- K=2: one author with eight proposals + two errors → stage fails ----

    @Test
    void oneAuthorEightProposalsTwoErrors_belowK2_stageFails() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(successPort(8), WriterRole.ComedyMechanism.ABSURD, 8),
                slot(errorPort()),
                slot(errorPort()));
        WritersRoomService service = buildService(slots, 2, 3, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .expectError(WritersRoomService.StageFailedException.class)
                .verify();
    }

    // ---- All errors → stage fails ----

    @Test
    void allAuthorsError_stageFails() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(errorPort()),
                slot(errorPort()));
        WritersRoomService service = buildService(slots, 1, 2, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .expectError(WritersRoomService.StageFailedException.class)
                .verify();
    }

    // ---- No fallback: errors stay empty, no alternative provider is tried ----

    @Test
    void authorError_doesNotFallbackToAnotherProvider_authorContributesNothing() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(successPort(3)),
                slot(errorPort()));
        WritersRoomService service = buildService(slots, 1, 2, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .assertNext(result -> {
                    assertThat(result.successfulAuthors()).isEqualTo(1);
                    assertThat(result.totalCandidates()).isEqualTo(3);
                })
                .verifyComplete();
    }

    // ---- Concurrency limit: at most N authors run simultaneously ----
    // With concurrency=3 and 6 authors each taking 1s, the stage needs 2 rounds
    // (3 at T=0..1s, then 3 at T=1s..2s). Result arrives at T≈2s, not at T=1s.
    // If concurrency were 6, all would run in parallel and finish at T=1s.

    @Test
    void concurrencyLimitEnforced() {
        int numberOfAuthors = 6;
        int concurrency = 3;

        List<WritersRoomService.AuthorSlot> slots = IntStream.range(0, numberOfAuthors)
                .mapToObj(i -> slot(new LlmPort() {
                    @Override
                    public Mono<String> call(String role, String promptVersion,
                                              String systemPrompt, String userMessage,
                                              int maxTokens, ThinkingConfig thinking) {
                        return Mono.delay(Duration.ofSeconds(1)).thenReturn(okJson(1));
                    }
                    @Override public String modelName() { return "test"; }
                    @Override public String provider() { return "test"; }
                }))
                .toList();

        WritersRoomService service = buildService(slots, 1, concurrency, Duration.ofMinutes(1));

        // At T=1001ms: first batch done, second batch started — no result yet
        // At T=1999ms: second batch still running — still no result
        // At T=2000ms: second batch done — result arrives
        StepVerifier.withVirtualTime(() -> service.run(GENERATION_ID, REQUEST, null, List.of()))
                .thenAwait(Duration.ofMillis(1001))
                .expectNoEvent(Duration.ofMillis(998))
                .thenAwait(Duration.ofMillis(1))
                .assertNext(result -> assertThat(result.successfulAuthors()).isEqualTo(numberOfAuthors))
                .verifyComplete();
    }

    // ---- Stage timeout: interrupts pending authors, uses collected responses (K met) ----

    @Test
    void stageTimeoutInterruptsPending_meetsK_stageSucceeds() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(successPort(3)),       // responds immediately
                slot(neverRespondingPort()), // never responds
                slot(neverRespondingPort())); // never responds
        WritersRoomService service = buildService(slots, 1, 3, Duration.ofSeconds(10));

        StepVerifier.withVirtualTime(() -> service.run(GENERATION_ID, REQUEST, null, List.of()))
                .thenAwait(Duration.ofSeconds(10))
                .assertNext(result -> {
                    assertThat(result.successfulAuthors()).isEqualTo(1);
                    assertThat(result.totalCandidates()).isEqualTo(3);
                })
                .verifyComplete();
    }

    // ---- Stage timeout: collected results below K → stage fails ----

    @Test
    void stageTimeoutInterruptsPending_belowK_stageFails() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(neverRespondingPort()),
                slot(neverRespondingPort()),
                slot(neverRespondingPort()));
        WritersRoomService service = buildService(slots, 1, 3, Duration.ofSeconds(10));

        StepVerifier.withVirtualTime(() -> service.run(GENERATION_ID, REQUEST, null, List.of()))
                .thenAwait(Duration.ofSeconds(10))
                .expectError(WritersRoomService.StageFailedException.class)
                .verify();
    }

    // ---- Candidates are saved with their author's technique and model ----

    @Test
    void candidatesSavedWithProviderAndModel() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(successPort(2, "my-provider", "my-model")));
        WritersRoomService service = buildService(slots, 1, 1, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .assertNext(result -> assertThat(result.totalCandidates()).isEqualTo(2))
                .verifyComplete();

        verify(candidateService, atLeastOnce())
                .save(eq(GENERATION_ID), any(), any(), eq("my-provider"), eq("my-model"), any());
    }

    // ---- Candidates from erroring authors are NOT saved ----

    @Test
    void errorsDoNotContributeCandidates_nothingSaved() {
        List<WritersRoomService.AuthorSlot> slots = List.of(
                slot(errorPort()),
                slot(errorPort()));
        WritersRoomService service = buildService(slots, 1, 2, Duration.ofSeconds(30));

        StepVerifier.create(service.run(GENERATION_ID, REQUEST, null, List.of()))
                .expectError(WritersRoomService.StageFailedException.class)
                .verify();

        verify(candidateService, never()).save(any(), any(), any(), any(), any(), any());
    }
}
