package pl.bankzartow.post;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link JokeOrchestrator} using Mockito to mock {@link LlmClient}.
 * No real Anthropic API is called.
 *
 * The same mock is passed for all four role clients (writer, critic, doctor, analyzer)
 * so that sequential thenReturn stubs cover all roles in pipeline order:
 * Analyzer (1st call) → Writer (2nd) → Critic1 (3rd) → Doctor (4th, if needed)
 * → Critic2/re-review (5th, only when Doctor produced usable versions).
 */
@ExtendWith(MockitoExtension.class)
class JokeOrchestratorTest {

    @Mock
    LlmClient mockClient;

    private JokeOrchestrator orchestrator;
    private final PromptLoader promptLoader = new PromptLoader();

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");

    @BeforeEach
    void setUp() {
        orchestrator = new JokeOrchestrator(mockClient, mockClient, mockClient, mockClient,
                true, true, true, promptLoader);
    }

    // ---- Helpers for filtering GenerationEvent streams ----

    /** Returns only EndingProposed events (skips stage signals). */
    private static Flux<GenerationEvent.EndingProposed> proposals(JokeOrchestrator orch) {
        return orch.generate(REQUEST)
                .filter(e -> e instanceof GenerationEvent.EndingProposed)
                .cast(GenerationEvent.EndingProposed.class);
    }

    /** Returns ending texts only (skips stage signals). */
    private static Flux<String> texts(JokeOrchestrator orch) {
        return proposals(orch).map(ep -> ep.ending().text());
    }

    /** Drops stage signals; errors and proposals pass through unchanged. */
    private static Flux<GenerationEvent> noStages(JokeOrchestrator orch) {
        return orch.generate(REQUEST)
                .filter(e -> !(e instanceof GenerationEvent.StageReached));
    }

    // ---- JSON helpers ----

    private static final String[] TECHNIQUES =
            {"irony", "absurd", "misdirection", "sarcasm", "wordplay", "observation", "inversion"};

    private static Mono<String> analyzerJson() {
        return Mono.just("{\"jokeType\":\"ANECDOTE\",\"language\":\"pl\","
                + "\"keywords\":[\"droga\"],\"preferredMechanisms\":[\"MISDIRECTION\"],"
                + "\"semanticAssociations\":[\"podróż\"],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}");
    }

    private static String writerOkJson(String... proposals) {
        StringBuilder sb = new StringBuilder("{\"status\":\"OK\",\"proposals\":[");
        for (int i = 0; i < proposals.length; i++) {
            if (i > 0) sb.append(",");
            String id = "w" + (i + 1);
            String technique = TECHNIQUES[i % TECHNIQUES.length];
            sb.append("{\"id\":\"").append(id).append("\",\"text\":\"")
              .append(proposals[i]).append("\",\"technique\":\"").append(technique)
              .append("\",\"selfScore\":8}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String writerOkJsonWithScores(String[] proposals, int[] selfScores) {
        StringBuilder sb = new StringBuilder("{\"status\":\"OK\",\"proposals\":[");
        for (int i = 0; i < proposals.length; i++) {
            if (i > 0) sb.append(",");
            String id = "w" + (i + 1);
            String technique = TECHNIQUES[i % TECHNIQUES.length];
            sb.append("{\"id\":\"").append(id).append("\",\"text\":\"")
              .append(proposals[i]).append("\",\"technique\":\"").append(technique)
              .append("\",\"selfScore\":").append(selfScores[i]).append("}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String criticJson(String... decisionsAndIds) {
        // pairs: id, decision, scores all 7 → composite = 7.0
        StringBuilder sb = new StringBuilder("{\"reviews\":[");
        for (int i = 0; i < decisionsAndIds.length; i += 2) {
            if (i > 0) sb.append(",");
            String id = decisionsAndIds[i];
            String decision = decisionsAndIds[i + 1];
            sb.append("{\"id\":\"").append(id).append("\","
                    + "\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,\"spojnosc\":7,"
                    + "\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                    + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"strong\","
                    + "\"weaknesses\":\"none\",\"suggestions\":\"none\","
                    + "\"decision\":\"").append(decision).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String criticJsonWithScores(String id, String decision,
                                                int potencjal, int zaskoczenie) {
        return "{\"reviews\":[{\"id\":\"" + id + "\","
                + "\"scores\":{\"potencjal_komediowy\":" + potencjal
                + ",\"zaskoczenie\":" + zaskoczenie
                + ",\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                + "\"composite\":0.0,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\","
                + "\"decision\":\"" + decision + "\"}]}";
    }

    /** Builds one review object (not wrapped in {"reviews":[...]}) with uniform scores. */
    private static String criticReviewJson(String id, String decision, int uniformScore) {
        return "{\"id\":\"" + id + "\","
                + "\"scores\":{\"potencjal_komediowy\":" + uniformScore
                + ",\"zaskoczenie\":" + uniformScore
                + ",\"spojnosc\":" + uniformScore
                + ",\"oryginalnosc\":" + uniformScore
                + ",\"naturalnosc\":" + uniformScore
                + ",\"rytm\":" + uniformScore + "},"
                + "\"composite\":0.0,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\","
                + "\"decision\":\"" + decision + "\"}";
    }

    /** Wraps one or more review objects into a full Critic JSON response. */
    private static String criticJsonMultiple(String... reviewObjects) {
        StringBuilder sb = new StringBuilder("{\"reviews\":[");
        for (int i = 0; i < reviewObjects.length; i++) {
            if (i > 0) sb.append(",");
            sb.append(reviewObjects[i]);
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String doctorOkJson(String proposalId, String... versions) {
        StringBuilder sb = new StringBuilder("{\"results\":[{\"status\":\"OK\",\"id\":\"")
                .append(proposalId).append("\",\"versions\":[");
        for (int i = 0; i < versions.length; i += 2) {
            if (i > 0) sb.append(",");
            String variant = versions[i];
            String text = versions[i + 1];
            sb.append("{\"variant\":\"").append(variant).append("\",\"text\":\"")
              .append(text).append("\"}");
        }
        sb.append("]}]}");
        return sb.toString();
    }

    private static String doctorDiscardJson(String proposalId) {
        return "{\"results\":[{\"status\":\"DISCARD\",\"id\":\"" + proposalId
                + "\",\"versions\":[]}]}";
    }

    // ---- Tests ----

    @Test
    void happyPathAllAccepted() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta pierwsza", "Puenta druga")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "ACCEPT"))
                );

        StepVerifier.create(proposals(orchestrator))
                .expectNextCount(2)
                .verifyComplete();

        // Doctor should NOT be called when all proposals are ACCEPT; second Critic neither
        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void revisePath() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta pierwsza")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.just(doctorOkJson("w1", "stronger_surprise", "Poprawiona puenta")),
                        Mono.just(criticJson("w1::stronger_surprise", "ACCEPT"))
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Poprawiona puenta"))
                .verifyComplete();

        // Analyzer + Writer + Critic1 + Doctor + Critic2(re-review) = 5 calls
        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void rejectPath() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta odrzucona")),
                        Mono.just(criticJson("w1", "REJECT"))
                );

        // The only proposal is REJECTed → no usable punchline → the stream ends with an
        // error (not a silent empty completion) so the UI gets an explicit signal.
        StepVerifier.create(noStages(orchestrator))
                .expectError(JokeOrchestrator.NoUsablePunchlineException.class)
                .verify();
    }

    @Test
    void noSuitablePunchlineEndsStreamWithError() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just("{\"status\":\"NO_SUITABLE_PUNCHLINE\",\"proposals\":[]}")
                );

        StepVerifier.create(noStages(orchestrator))
                .expectErrorMatches(e -> e.getMessage().contains("NO_SUITABLE_PUNCHLINE"))
                .verify();
    }

    @Test
    void writerCallFailureEndsStreamWithError() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.error(new LlmPort.LlmCallException("Writer failed"))
                );

        StepVerifier.create(noStages(orchestrator))
                .expectError(LlmPort.LlmCallException.class)
                .verify();
    }

    @Test
    void criticCallFailureEndsStreamWithError() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta")),
                        Mono.error(new LlmPort.LlmCallException("Critic failed"))
                );

        StepVerifier.create(noStages(orchestrator))
                .expectError(LlmPort.LlmCallException.class)
                .verify();
    }

    @Test
    void doctorCallFailureEndsStreamWithError() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.error(new LlmPort.LlmCallException("Doctor failed"))
                );

        StepVerifier.create(noStages(orchestrator))
                .expectError(LlmPort.LlmCallException.class)
                .verify();
    }

    @Test
    void sortsByCompositeScoreDescending() {
        // w1 has lower scores (5,5), w2 has higher scores (9,9)
        // composite w1: (5*30+5*20+5*15+5*15+5*10+5*10)/100 = 5.0
        // composite w2: (9*30+9*20+9*15+9*15+9*10+9*10)/100 = 9.0
        // w2 should come first
        String writerResp = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta niska\",\"technique\":\"irony\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Puenta wysoka\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";
        String criticResp = "{\"reviews\":["
                + "{\"id\":\"w1\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,"
                + "\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                + "{\"id\":\"w2\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,"
                + "\"spojnosc\":9,\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                + "]}";

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerResp),
                        Mono.just(criticResp)
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta wysoka"))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta niska"))
                .verifyComplete();
    }

    @Test
    void emitsAsFluxInOrder() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("A", "B", "C")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "ACCEPT", "w3", "ACCEPT"))
                );

        java.util.List<String> emitted = new java.util.ArrayList<>();
        StepVerifier.create(texts(orchestrator).doOnNext(emitted::add))
                .expectNextCount(3)
                .verifyComplete();

        assertThat(emitted).hasSize(3);
    }

    @Test
    void doctorDiscardsAreExcludedFromResult() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta do odrzucenia")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.just(doctorDiscardJson("w1"))
                );

        // The single REVISE proposal is DISCARDed by the Doctor → syntheticCandidates empty
        // → second Critic not called → final list empty → error.
        StepVerifier.create(noStages(orchestrator))
                .expectError(JokeOrchestrator.NoUsablePunchlineException.class)
                .verify();

        // Doctor DISCARD → no syntheticCandidates → second Critic skipped: 4 calls total
        verify(mockClient, org.mockito.Mockito.times(4)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void mixedAcceptAndReviseProducesCorrectResults() {
        // Doctor returns two versions; re-review gives stronger_surprise higher composite
        // so it beats the shorter version.
        String reReviewResp = criticJsonMultiple(
                criticReviewJson("w2::shorter", "ACCEPT", 5),          // composite 5.0
                criticReviewJson("w2::stronger_surprise", "ACCEPT", 9)  // composite 9.0
        );

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Zaakceptowana", "Do rewizji")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "REVISE")),
                        Mono.just(doctorOkJson("w2", "shorter", "Shorter version",
                                "stronger_surprise", "Surprise version")),
                        Mono.just(reReviewResp)
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isIn("Zaakceptowana", "Surprise version"))
                .consumeNextWith(t -> assertThat(t).isIn("Zaakceptowana", "Surprise version"))
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void emptyWriterProposalsEndsWithError() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just("{\"status\":\"OK\",\"proposals\":[]}")
                );

        StepVerifier.create(noStages(orchestrator))
                .expectErrorMatches(e -> e.getMessage().contains("no proposals"))
                .verify();
    }

    @Test
    void doctorSingleVersionSelectedByReReview() {
        // Doctor returns only one version (no stronger_surprise); second Critic evaluates it
        // and accepts it — that is the final result.
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Original")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.just(doctorOkJson("w1", "shorter", "Shorter version")),
                        Mono.just(criticJson("w1::shorter", "ACCEPT"))
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Shorter version"))
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void doctorNotCalledWhenNoRevisals() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta")),
                        Mono.just(criticJson("w1", "REJECT"))
                );

        // All REJECTed → error; Doctor still must not be called (no REVISE items).
        StepVerifier.create(noStages(orchestrator))
                .expectError(JokeOrchestrator.NoUsablePunchlineException.class)
                .verify();

        // Analyzer, Writer and Critic called — Doctor not called (no REVISE items)
        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void sortingUsesJavaComputedCompositeNotJsonCompositeField() {
        // Regression: the Critic JSON reports composite=0.0 for both, but the Java-side
        // composite (from scores) must drive the ordering. w1 has higher potencjal/
        // zaskoczenie than w2, so despite both JSON composites being 0.0, w1 must sort first.
        // w1 scores: potencjal=9, zaskoczenie=9 (rest 5) → (9*30+9*20+5*15+5*15+5*10+5*10)/100
        //   = (270+180+75+75+50+50)/100 = 700/100 = 7.0
        // w2 scores: potencjal=2, zaskoczenie=2 (rest 5) → (2*30+2*20+5*15+5*15+5*10+5*10)/100
        //   = (60+40+75+75+50+50)/100 = 350/100 = 3.5
        String writerResp = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta mocna\",\"technique\":\"irony\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Puenta slaba\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";
        // Both reviews declare composite 0.0 in JSON via criticJsonWithScores; merge two.
        String criticW1 = criticJsonWithScores("w1", "ACCEPT", 9, 9);
        String criticW2 = criticJsonWithScores("w2", "ACCEPT", 2, 2);
        String criticResp = "{\"reviews\":["
                + criticW1.substring(criticW1.indexOf('[') + 1, criticW1.lastIndexOf(']'))
                + ","
                + criticW2.substring(criticW2.indexOf('[') + 1, criticW2.lastIndexOf(']'))
                + "]}";

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerResp),
                        Mono.just(criticResp)
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta mocna"))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta slaba"))
                .verifyComplete();
    }

    @Test
    void analyzerFailureContinuesPipelineWithoutAnalysis() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        Mono.error(new LlmPort.LlmCallException("Analyzer failed")),
                        Mono.just(writerOkJson("Puenta bez analizy")),
                        Mono.just(criticJson("w1", "ACCEPT"))
                );

        // Pipeline continues despite analyzer failure — result is produced normally
        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta bez analizy"))
                .verifyComplete();
    }

    @Test
    void analyzerCalledExactlyOncePerGeneration() {
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta")),
                        Mono.just(criticJson("w1", "ACCEPT"))
                );

        StepVerifier.create(proposals(orchestrator))
                .expectNextCount(1)
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(1))
                .call(any(), any(), eq(JokeAnalyzerRole.SYSTEM_PROMPT), any(), anyInt(), any());
    }

    // ---- New tests for Doctor re-review (T-031) ----

    @Test
    void doctorReReviewFreshScoreDrivesOrdering() {
        // w1 ACCEPT composite 8.0, w2 REVISE composite 7.0 (old code would use 7.0 as proxy).
        // Doctor improves w2 → re-review gives composite 9.0 (fresh score).
        // New code: w2 (9.0) sorted before w1 (8.0).
        // Old code: w2 (7.0 stale) sorted after w1 (8.0) — wrong.
        String writerResp = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta z w1\",\"technique\":\"irony\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Puenta z w2\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";
        String firstCriticResp = criticJsonMultiple(
                criticReviewJson("w1", "ACCEPT", 8),   // composite 8.0
                criticReviewJson("w2", "REVISE", 7)    // composite 7.0
        );
        String reReviewResp = criticJsonMultiple(
                criticReviewJson("w2::stronger_surprise", "ACCEPT", 9)  // fresh composite 9.0
        );

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerResp),
                        Mono.just(firstCriticResp),
                        Mono.just(doctorOkJson("w2", "stronger_surprise", "Poprawiona w2")),
                        Mono.just(reReviewResp)
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Poprawiona w2"))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta z w1"))
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void doctorReReviewRejectAllVariantsOmitsItem() {
        // w1 ACCEPT, w2 REVISE → Doctor OK → re-review REJECTs all w2 variants.
        // Expected: only w1 appears in final result (w2 doctor version dropped entirely).
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Zaakceptowana", "Do rewizji")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "REVISE")),
                        Mono.just(doctorOkJson("w2", "shorter", "Shorter version")),
                        Mono.just(criticJson("w2::shorter", "REJECT"))
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Zaakceptowana"))
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void doctorReReviewPicksHighestCompositeVariant() {
        // Doctor returns 3 variants; re-review assigns different composites:
        // shorter=5.0, stronger_surprise=9.0, different_mechanism=7.0.
        // Expected: stronger_surprise wins by composite, NOT by heuristic name preference.
        String reReviewResp = criticJsonMultiple(
                criticReviewJson("w1::shorter", "ACCEPT", 5),              // composite 5.0
                criticReviewJson("w1::stronger_surprise", "ACCEPT", 9),    // composite 9.0
                criticReviewJson("w1::different_mechanism", "ACCEPT", 7)   // composite 7.0
        );

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Original")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.just(doctorOkJson("w1",
                                "shorter", "Krótsza wersja",
                                "stronger_surprise", "Silniejsze zaskoczenie",
                                "different_mechanism", "Inny mechanizm")),
                        Mono.just(reReviewResp)
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Silniejsze zaskoczenie"))
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void noReviseItemsSkipsSecondCriticCall() {
        // Mix of ACCEPT and REJECT — no REVISE items → Doctor not called, second Critic not called.
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Zaakceptowana", "Odrzucona")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "REJECT"))
                );

        StepVerifier.create(texts(orchestrator))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Zaakceptowana"))
                .verifyComplete();

        // Analyzer + Writer + Critic1 only — no Doctor, no second Critic
        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- Pipeline toggle tests (T-034) ----

    @Test
    void analyzerDisabledSkipsAnalyzerCall() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, false, true, true, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        Mono.just(writerOkJson("Puenta bez analizy")),
                        Mono.just(criticJson("w1", "ACCEPT"))
                );

        StepVerifier.create(texts(orch))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Puenta bez analizy"))
                .verifyComplete();

        verify(mockClient, never()).call(any(), any(), eq(JokeAnalyzerRole.SYSTEM_PROMPT), any(), anyInt(), any());
        verify(mockClient, org.mockito.Mockito.times(2)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void criticDisabledReturnsRawWriterProposals() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, true, false, true, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta A", "Puenta B"))
                );

        StepVerifier.create(proposals(orch))
                .expectNextCount(2)
                .verifyComplete();

        verify(mockClient, never()).call(any(), any(), eq(CriticRole.SYSTEM_PROMPT), any(), anyInt(), any());
        verify(mockClient, never()).call(any(), any(), eq(DoctorRole.SYSTEM_PROMPT), any(), anyInt(), any());
        verify(mockClient, org.mockito.Mockito.times(2)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void criticDisabledPreservesWriterProposalOrder() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, false, false, true, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(writerOkJson("First", "Second", "Third")));

        java.util.List<String> emitted = new java.util.ArrayList<>();
        StepVerifier.create(texts(orch).doOnNext(emitted::add))
                .expectNextCount(3)
                .verifyComplete();

        assertThat(emitted).containsExactly("First", "Second", "Third");
        verify(mockClient, org.mockito.Mockito.times(1)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void criticDisabledSortsBySelfScoreDescending() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, false, false, true, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(writerOkJsonWithScores(
                        new String[] {"Weak", "Strongest", "Medium"},
                        new int[] {7, 10, 8})));

        java.util.List<String> emitted = new java.util.ArrayList<>();
        StepVerifier.create(texts(orch).doOnNext(emitted::add))
                .expectNextCount(3)
                .verifyComplete();

        assertThat(emitted).containsExactly("Strongest", "Medium", "Weak");
    }

    @Test
    void criticDisabledCapsAtThreeProposalsEvenWithMoreGeneratedByWriter() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, false, false, true, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(writerOkJsonWithScores(
                        new String[] {"A", "B", "C", "D", "E"},
                        new int[] {7, 10, 9, 8, 7})));

        java.util.List<String> emitted = new java.util.ArrayList<>();
        StepVerifier.create(texts(orch).doOnNext(emitted::add))
                .expectNextCount(3)
                .verifyComplete();

        // Top 3 by selfScore: B(10), C(9), D(8) — never exceeds AlternateEndingsService.maxCount
        // (default 5), so no trailing LimitExceeded error event.
        assertThat(emitted).containsExactly("B", "C", "D");
    }

    @Test
    void doctorDisabledDiscardsReviseKeepsOnlyAccept() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, true, true, false, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Zaakceptowana", "Do rewizji")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "REVISE"))
                );

        StepVerifier.create(texts(orch))
                .consumeNextWith(t -> assertThat(t).isEqualTo("Zaakceptowana"))
                .verifyComplete();

        verify(mockClient, never()).call(any(), any(), eq(DoctorRole.SYSTEM_PROMPT), any(), anyInt(), any());
        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void doctorDisabledAllReviseProducesError() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, true, true, false, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Do rewizji")),
                        Mono.just(criticJson("w1", "REVISE"))
                );

        StepVerifier.create(noStages(orch))
                .expectError(JokeOrchestrator.NoUsablePunchlineException.class)
                .verify();

        verify(mockClient, never()).call(any(), any(), eq(DoctorRole.SYSTEM_PROMPT), any(), anyInt(), any());
        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void allFlagsEnabledSameAsBefore() {
        // Regression: all flags true behaves identically to the full pipeline.
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta pierwsza", "Puenta druga")),
                        Mono.just(criticJson("w1", "ACCEPT", "w2", "ACCEPT"))
                );

        StepVerifier.create(proposals(orchestrator))
                .expectNextCount(2)
                .verifyComplete();

        verify(mockClient, org.mockito.Mockito.times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- compositeScore propagation tests (T-094) ----

    @Test
    void acceptedProposalCarriesCompositeScore() {
        // criticJson uses uniform scores=7 → Java-computed composite=7.0
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta z oceną")),
                        Mono.just(criticJson("w1", "ACCEPT"))
                );

        StepVerifier.create(proposals(orchestrator))
                .consumeNextWith(ep -> assertThat(ep.ending().compositeScore()).isEqualTo(7.0))
                .verifyComplete();
    }

    @Test
    void doctorRevisedProposalCarriesReReviewCompositeScore() {
        // After REVISE + Doctor + re-review(score=8), the ending must carry composite=8.0 (not 7.0)
        String reReviewResp = criticJsonMultiple(
                criticReviewJson("w1::stronger_surprise", "ACCEPT", 8));

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Original")),
                        Mono.just(criticJson("w1", "REVISE")),
                        Mono.just(doctorOkJson("w1", "stronger_surprise", "Poprawiona")),
                        Mono.just(reReviewResp)
                );

        StepVerifier.create(proposals(orchestrator))
                .consumeNextWith(ep -> assertThat(ep.ending().compositeScore()).isEqualTo(8.0))
                .verifyComplete();
    }

    @Test
    void criticDisabledProposalHasNullCompositeScore() {
        JokeOrchestrator orch = new JokeOrchestrator(
                mockClient, mockClient, mockClient, mockClient, false, false, false, promptLoader);
        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(writerOkJson("Puenta bez krytyka")));

        StepVerifier.create(proposals(orch))
                .consumeNextWith(ep -> assertThat(ep.ending().compositeScore()).isNull())
                .verifyComplete();
    }

    @Test
    void zeroCompositeScoreIsValid() {
        // All Critic scores=0 → Java-computed composite=0.0, which is NOT null
        String zeroScoreResp = criticJsonMultiple(criticReviewJson("w1", "ACCEPT", 0));

        when(mockClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(
                        analyzerJson(),
                        Mono.just(writerOkJson("Puenta z zerową oceną")),
                        Mono.just(zeroScoreResp)
                );

        StepVerifier.create(proposals(orchestrator))
                .consumeNextWith(ep -> {
                    assertThat(ep.ending().compositeScore()).isNotNull();
                    assertThat(ep.ending().compositeScore()).isEqualTo(0.0);
                })
                .verifyComplete();
    }
}
