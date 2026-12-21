package pl.bankzartow.post;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for ranker integration in {@link WidePipelineOrchestrator}.
 */
@ExtendWith(MockitoExtension.class)
class WidePipelineOrchestratorRankerTest {

    @Mock LlmPort analyzerClient;
    @Mock WritersRoomService writersRoom;
    @Mock GenerationCandidateRepository candidateRepository;
    @Mock DeterministicCandidateFilter candidateFilter;
    @Mock GenerationCandidateService generationCandidateService;
    @Mock LlmPort criticClient;
    @Mock LlmPort doctorClient;
    @Mock LlmPort rankerClient;

    private final PromptLoader promptLoader = new PromptLoader();
    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");
    private static final int MAX_COUNT = 3;

    private static GenerationCandidate mockCandidate(long id, String punchline, String technique) {
        GenerationCandidate c = mock(GenerationCandidate.class);
        when(c.getId()).thenReturn(id);
        when(c.getPunchline()).thenReturn(punchline);
        when(c.getTechnique()).thenReturn(technique);
        return c;
    }

    private void stubWritersRoom(List<GenerationCandidate> candidates, FilterResult filterResult) {
        when(writersRoom.run(any(), any(), any(), any()))
                .thenReturn(Mono.just(
                        new WritersRoomService.WritersRoomResult(1, candidates.size())));
        when(candidateRepository.findByGenerationIdOrderByIdAsc(any())).thenReturn(candidates);
        when(candidateFilter.filterExisting(any(), any(), any())).thenReturn(filterResult);
    }

    private static String acceptAllJson(String userPrompt) {
        StringBuilder sb = new StringBuilder("{\"reviews\":[");
        boolean first = true;
        for (String line : userPrompt.split("\n")) {
            if (line.startsWith("ID: ")) {
                String id = line.substring(4).trim();
                if (!first) sb.append(",");
                sb.append("{\"id\":\"").append(id).append("\","
                        + "\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,"
                        + "\"spojnosc\":7,\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}");
                first = false;
            }
        }
        return sb.append("]}").toString();
    }

    private WidePipelineOrchestrator orchestratorWithRanker(boolean rankerEnabled,
                                                              int topSize,
                                                              int poolSize) {
        return new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, false, MAX_COUNT, 2, Integer.MAX_VALUE,
                rankerEnabled ? rankerClient : null,
                rankerEnabled, topSize, poolSize, promptLoader);
    }

    // ---- rankerEnabled=false: no ranker calls, same behavior as before ----

    @Test
    void rankerDisabled_noRankerClientCalls() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(false, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(2)
                .verifyComplete();

        verify(rankerClient, never()).call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- single candidate: ranker not invoked ----

    @Test
    void singleCandidate_rankerNotInvoked() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(1)
                .verifyComplete();

        verify(rankerClient, never()).call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- candidate with lowest composite wins when ranker picks it first ----

    @Test
    void candidateWithLowestComposite_winsWhenRankerPicksItFirst() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 1, 48);

        // Two candidates with different scores: 9.0 (high) and 2.0 (low)
        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta Wysoka", "ABSURD"),
                mockCandidate(2L, "Puenta Niska", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    return Mono.just("{\"reviews\":["
                            + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,"
                            + "\"spojnosc\":9,\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                            + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                            + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                            + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":2,\"zaskoczenie\":2,"
                            + "\"spojnosc\":2,\"oryginalnosc\":2,\"naturalnosc\":2,\"rytm\":2},"
                            + "\"composite\":2.0,\"justification\":\"ok\",\"strongest\":\"s\","
                            + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                            + "]}");
                });

        // Ranker picks Puenta Niska (index 1 in pool, lowest composite) as best
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    // Find which p-id corresponds to "Puenta Niska"
                    String pIdForNiska = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta Niska") && line.startsWith("p")) {
                            pIdForNiska = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForNiska + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        // Puenta Niska wins: ranker put it first (score=1000), Puenta Wysoka follows (score=9.0)
        assertThat(resultTexts.get(0)).isEqualTo("Puenta Niska");
    }

    // ---- ranker ordering replaces composite ordering for final selection ----

    @Test
    void rankerOrder_appliedBeforeMechanismLimit() {
        // 3 ABSURD candidates (composite 9, 8, 7), 1 GRA_SLOW candidate (composite 6)
        // maxPerMechanism=1, maxCount=2 → by composite: ABSURD(9), GRA_SLOW(6)
        // ranker puts GRA_SLOW first, ABSURD(7) second → result: GRA_SLOW, ABSURD(7)
        WidePipelineOrchestrator orch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, false, 2, 1, Integer.MAX_VALUE,
                rankerClient, true, 10, 48, promptLoader);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Absurd9", "ABSURD"),
                mockCandidate(2L, "Absurd8", "ABSURD"),
                mockCandidate(3L, "Absurd7", "ABSURD"),
                mockCandidate(4L, "GraSlow6", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,\"spojnosc\":9,"
                        + "\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                        + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                        + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"3\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,\"spojnosc\":7,"
                        + "\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"4\",\"scores\":{\"potencjal_komediowy\":6,\"zaskoczenie\":6,\"spojnosc\":6,"
                        + "\"oryginalnosc\":6,\"naturalnosc\":6,\"rytm\":6},"
                        + "\"composite\":6.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // Ranker picks GraSlow6 first, then Absurd7 second
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdForGra = null, pIdForAbsurd7 = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("GraSlow6") && line.startsWith("p")) {
                            pIdForGra = line.split(":")[0].trim();
                        }
                        if (line.contains("Absurd7") && line.startsWith("p")) {
                            pIdForAbsurd7 = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForGra + "\",\"" + pIdForAbsurd7 + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        assertThat(resultTexts).containsExactly("GraSlow6", "Absurd7");
    }

    // ---- pool trimming to rankerPoolSize ----

    @Test
    void poolTrimming_onlyTopByCompositeSentToRanker() {
        int poolSize = 2;
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, poolSize);

        // 3 candidates, poolSize=2 → only 2 with highest composite sent to ranker
        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"),
                mockCandidate(3L, "Puenta C", "ODWROCENIE"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,\"spojnosc\":9,"
                        + "\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                        + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                        + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"3\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,\"spojnosc\":5,"
                        + "\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                        + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        List<String> rankerSawTexts = new ArrayList<>();
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) {
                            rankerSawTexts.add(line);
                        }
                    }
                    return Mono.just("{\"ranking\":[]}");
                });

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // Ranker should have seen only 2 punchlines (top 2 by composite: A and B)
        assertThat(rankerSawTexts).hasSize(2);
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("Puenta C"))).isFalse();
    }

    // ---- fallback to composite on empty ranker list ----

    @Test
    void emptyRankerResult_fallsBackToCompositeOrdering() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,"
                        + "\"spojnosc\":9,\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                        + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,"
                        + "\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                        + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // Ranker returns empty list → fallback to composite ordering
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"ranking\":[]}"));

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        // Fallback: composite order = A (9.0) first, B (5.0) second
        assertThat(resultTexts.get(0)).isEqualTo("Puenta A");
        assertThat(resultTexts.get(1)).isEqualTo("Puenta B");
    }

    // ---- fallback on ranker error ----

    @Test
    void rankerError_fallsBackToCompositeOrdering() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,"
                        + "\"spojnosc\":9,\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                        + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,"
                        + "\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                        + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // Ranker throws an error → generation must NOT fail, falls back to composite
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.error(new LlmPort.LlmCallException("Ranker timed out")));

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        assertThat(resultTexts.get(0)).isEqualTo("Puenta A");
    }

    // ---- unranked candidates supplement to maxCount ----

    @Test
    void unrankedCandidates_supplementFinalListByComposite() {
        // topSize=1 (ranker returns 1), maxCount=3 → 2 more filled from unranked by composite
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 1, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"),
                mockCandidate(3L, "Puenta C", "ODWROCENIE"),
                mockCandidate(4L, "Puenta D", "ANTYKLIMAKS"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        // Composites: A=9, B=8, C=7, D=6
        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":9,\"zaskoczenie\":9,\"spojnosc\":9,"
                        + "\"oryginalnosc\":9,\"naturalnosc\":9,\"rytm\":9},"
                        + "\"composite\":9.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                        + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"3\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,\"spojnosc\":7,"
                        + "\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"4\",\"scores\":{\"potencjal_komediowy\":6,\"zaskoczenie\":6,\"spojnosc\":6,"
                        + "\"oryginalnosc\":6,\"naturalnosc\":6,\"rytm\":6},"
                        + "\"composite\":6.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // Ranker returns only Puenta D (lowest composite) as best
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdForD = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta D") && line.startsWith("p")) {
                            pIdForD = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForD + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // D ranked first (score=1000), then A and B by composite (9.0, 8.0)
        assertThat(resultTexts).hasSize(3);
        assertThat(resultTexts.get(0)).isEqualTo("Puenta D");
        assertThat(resultTexts).contains("Puenta A", "Puenta B");
    }

    // ---- stageSignal("ranker") emitted ----

    @Test
    void rankerEnabled_stageSignalEmitted() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"ranking\":[]}"));

        List<String> stageNames = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.StageReached)
                        .cast(GenerationEvent.StageReached.class)
                        .map(GenerationEvent.StageReached::stageName)
                        .doOnNext(stageNames::add))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(stageNames).contains("ranker");
    }

    // ---- applyRankerScores unit test ----

    @Test
    void applyRankerScores_rankedCandidatesGetHigherScoreThanComposite() {
        AlternateEnding endingA = new AlternateEnding("A", 9.0);
        AlternateEnding endingB = new AlternateEnding("B", 2.0);
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingA, "ABSURD");
        WidePipelineOrchestrator.ScoredCandidate b = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingB, "GRA_SLOW");

        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(a, b);
        List<WidePipelineOrchestrator.ScoredCandidate> pool = new ArrayList<>(all);

        // Ranker says "1" (index of b = candidate B) is best
        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of("1"));

        // B should now have score 1000.0 (ranked at pos 0), A keeps 9.0
        WidePipelineOrchestrator.ScoredCandidate resultA = result.stream()
                .filter(c -> c.ending().text().equals("A")).findFirst().orElseThrow();
        WidePipelineOrchestrator.ScoredCandidate resultB = result.stream()
                .filter(c -> c.ending().text().equals("B")).findFirst().orElseThrow();

        assertThat(resultB.composite()).isEqualTo(1000.0);
        assertThat(resultA.composite()).isEqualTo(9.0);
        // Critic composite preserved in ending
        assertThat(resultB.ending().compositeScore()).isEqualTo(2.0);
        assertThat(resultA.ending().compositeScore()).isEqualTo(9.0);
    }

    @Test
    void applyRankerScores_unknownIdIgnored() {
        AlternateEnding ending = new AlternateEnding("A", 9.0);
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, ending, "ABSURD");

        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(a);
        List<WidePipelineOrchestrator.ScoredCandidate> pool = new ArrayList<>(all);

        // Index 99 doesn't exist
        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of("99"));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).composite()).isEqualTo(9.0);
    }

    @Test
    void applyRankerScores_duplicateIdCountsFirstOccurrence() {
        AlternateEnding endingA = new AlternateEnding("A", 9.0);
        AlternateEnding endingB = new AlternateEnding("B", 2.0);
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingA, "ABSURD");
        WidePipelineOrchestrator.ScoredCandidate b = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingB, "GRA_SLOW");

        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(a, b);
        List<WidePipelineOrchestrator.ScoredCandidate> pool = new ArrayList<>(all);

        // "0" appears twice — only first position counts
        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of("0", "1", "0"));

        WidePipelineOrchestrator.ScoredCandidate resultA = result.stream()
                .filter(c -> c.ending().text().equals("A")).findFirst().orElseThrow();
        // A should have score 1000 (first position), not 998 (third position)
        assertThat(resultA.composite()).isEqualTo(1000.0);
    }
}
