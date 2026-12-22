package pl.bankzartow.post;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

    // ---- T-113: final order follows `ranking`, even when `scores` disagree with it ----

    @Test
    void finalOrder_followsRankingEvenWhenScoresDisagree() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 1, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta Wysoka", "ABSURD"),
                mockCandidate(2L, "Puenta Niska", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    return Mono.just(acceptAllJson(prompt));
                });

        // Ranker: scores say "Puenta Wysoka" (high score 90) beats "Puenta Niska" (score 10),
        // but `ranking` explicitly puts "Puenta Niska" first anyway. Final order must follow
        // `ranking`, not `scores` — scores are telemetry only, never a tie-breaker for selection.
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdWysoka = null;
                    String pIdNiska = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) {
                            if (line.contains("Puenta Wysoka")) pIdWysoka = line.split(":")[0].trim();
                            if (line.contains("Puenta Niska")) pIdNiska = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"scores\":{\"" + pIdWysoka + "\":90,\"" + pIdNiska + "\":10},"
                            + "\"ranking\":[\"" + pIdNiska + "\",\"" + pIdWysoka + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        // Final order follows `ranking` ("Niska" first), despite `scores` favoring "Wysoka".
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
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingA, "ABSURD", 0);
        WidePipelineOrchestrator.ScoredCandidate b = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingB, "GRA_SLOW", 0);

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
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, ending, "ABSURD", 0);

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
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingA, "ABSURD", 0);
        WidePipelineOrchestrator.ScoredCandidate b = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingB, "GRA_SLOW", 0);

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

    // ---- T-112: REVISE candidate and Doctor version both appear in pool ----

    @Test
    void reviseCandidate_originalAndDoctorVersionBothInPool() {
        // Critic: id "1" REVISE, id "2" ACCEPT; Doctor: revises id "1"; Critic2: accepts revised version
        // Expected: ranker receives both "Puenta A oryginal" (REVISE original) AND "Puenta A poprawiona" (Doctor)
        WidePipelineOrchestrator orch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, true, MAX_COUNT, 2, Integer.MAX_VALUE,
                rankerClient, true, 10, 48, promptLoader);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A oryginal", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    if (prompt.contains("ID: 1\n") && !prompt.contains("::")) {
                        return Mono.just("{\"reviews\":["
                                + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,"
                                + "\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                                + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REVISE\"},"
                                + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,"
                                + "\"spojnosc\":8,\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                                + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                                + "]}");
                    }
                    // Critic2 accepts the revised version
                    String userPrompt = inv.getArgument(3);
                    return Mono.just(acceptAllJson(userPrompt));
                });

        when(doctorClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"results\":[{\"id\":\"1\",\"status\":\"OK\","
                        + "\"versions\":[{\"variant\":\"A\",\"text\":\"Puenta A poprawiona\"}]}]}"));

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

        // Ranker must see both the REVISE original AND the Doctor version
        boolean sawOriginal = rankerSawTexts.stream().anyMatch(l -> l.contains("Puenta A oryginal"));
        boolean sawDoctor = rankerSawTexts.stream().anyMatch(l -> l.contains("Puenta A poprawiona"));
        assertThat(sawOriginal).as("REVISE original in ranker pool").isTrue();
        assertThat(sawDoctor).as("Doctor version in ranker pool").isTrue();
    }

    // ---- T-113: Doctor version that wins the final carries rankerScore/rankerPosition ----

    @Test
    void doctorVersionInFinal_carriesRankerScoreAndPosition() {
        // Same setup as reviseCandidate_originalAndDoctorVersionBothInPool, but the ranker
        // this time returns a real ranking+scores picking the Doctor version first. The Doctor
        // version has no row of its own in generation_candidate, so its rankerScore/rankerPosition
        // must be carried on the final AlternateEnding (generation_result), not persisted via
        // GenerationCandidateService.
        WidePipelineOrchestrator orch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, true, MAX_COUNT, 2, Integer.MAX_VALUE,
                rankerClient, true, 10, 48, promptLoader);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A oryginal", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    if (prompt.contains("ID: 1\n") && !prompt.contains("::")) {
                        return Mono.just("{\"reviews\":["
                                + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":5,\"zaskoczenie\":5,"
                                + "\"spojnosc\":5,\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                                + "\"composite\":5.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REVISE\"},"
                                + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,"
                                + "\"spojnosc\":8,\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                                + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                                + "]}");
                    }
                    String userPrompt = inv.getArgument(3);
                    return Mono.just(acceptAllJson(userPrompt));
                });

        when(doctorClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"results\":[{\"id\":\"1\",\"status\":\"OK\","
                        + "\"versions\":[{\"variant\":\"A\",\"text\":\"Puenta A poprawiona\"}]}]}"));

        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdDoctor = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":") && line.contains("Puenta A poprawiona")) {
                            pIdDoctor = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"scores\":{\"" + pIdDoctor + "\":77},"
                            + "\"ranking\":[\"" + pIdDoctor + "\"]}");
                });

        List<GenerationEvent.EndingProposed> finals = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .doOnNext(finals::add))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        GenerationEvent.EndingProposed doctorFinal = finals.stream()
                .filter(e -> e.ending().text().equals("Puenta A poprawiona"))
                .findFirst().orElseThrow(() -> new AssertionError("Doctor version missing from final"));

        assertThat(doctorFinal.ending().rankerScore()).isEqualTo(77);
        assertThat(doctorFinal.ending().rankerPosition()).isEqualTo(1);
    }

    // ---- T-114: REJECT candidate included in ranker pool ----

    @Test
    void rejectCandidate_includedInRankerPool_bothInFinal() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta Odrzucona", "ABSURD"),
                mockCandidate(2L, "Puenta Zaakceptowana", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":2,\"zaskoczenie\":2,"
                        + "\"spojnosc\":2,\"oryginalnosc\":2,\"naturalnosc\":2,\"rytm\":2},"
                        + "\"composite\":2.0,\"justification\":\"zle\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REJECT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,"
                        + "\"spojnosc\":8,\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // REJECT is in pool now → pool size = 2 → ranker IS called; ACCEPT ranked first
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdAccepted = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta Zaakceptowana") && line.startsWith("p")) {
                            pIdAccepted = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdAccepted + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)  // ACCEPT + REJECT both in pool, maxCount=3 but only 2 candidates
                .verifyComplete();

        // Both appear: REJECT is in pool, ranker is called (pool.size > 1)
        assertThat(resultTexts).contains("Puenta Zaakceptowana");
        assertThat(resultTexts).contains("Puenta Odrzucona");
        // ACCEPT ranked first by ranker
        assertThat(resultTexts.get(0)).isEqualTo("Puenta Zaakceptowana");
    }

    @Test
    void rejectCandidate_winsWhenRankerPicksItFirst() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta Odrzucona", "ABSURD"),
                mockCandidate(2L, "Puenta Zaakceptowana", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":2,\"zaskoczenie\":2,"
                        + "\"spojnosc\":2,\"oryginalnosc\":2,\"naturalnosc\":2,\"rytm\":2},"
                        + "\"composite\":2.0,\"justification\":\"zle\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REJECT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,"
                        + "\"spojnosc\":8,\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        // Ranker picks REJECT first — it wins the final despite lower composite
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdRejected = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta Odrzucona") && line.startsWith("p")) {
                            pIdRejected = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdRejected + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(2)
                .verifyComplete();

        // REJECT wins when ranker says so — by design, not a bug
        assertThat(resultTexts.get(0)).isEqualTo("Puenta Odrzucona");
    }

    @Test
    void poolTrimming_rejectDropsBeforeNoReview() {
        int poolSize = 2;
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, poolSize);

        // 3 candidates: id=1 ACCEPT (tier0, composite 8), id=2 no-review (tier2, composite 0),
        // id=3 REJECT (tier3, composite 4). poolSize=2 → trim 1 → REJECT (tier3) dropped first.
        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "ACCEPT-Candidate", "ABSURD"),
                mockCandidate(2L, "NoReview-Candidate", "GRA_SLOW"),
                mockCandidate(3L, "REJECT-Candidate", "ODWROCENIE"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        // id=1: ACCEPT, id=3: REJECT, id=2: omitted (no-review, tier2)
        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                        + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"3\",\"scores\":{\"potencjal_komediowy\":4,\"zaskoczenie\":4,\"spojnosc\":4,"
                        + "\"oryginalnosc\":4,\"naturalnosc\":4,\"rytm\":4},"
                        + "\"composite\":4.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REJECT\"}"
                        // id=2 intentionally omitted → no-review (tier2)
                        + "]}"));

        List<String> rankerSawTexts = new ArrayList<>();
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) rankerSawTexts.add(line);
                    }
                    return Mono.just("{\"ranking\":[]}");
                });

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // poolSize=2: ACCEPT (tier0) and no-review (tier2) survive; REJECT (tier3) dropped first
        assertThat(rankerSawTexts).hasSize(2);
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("ACCEPT-Candidate"))).isTrue();
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("NoReview-Candidate"))).isTrue();
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("REJECT-Candidate"))).isFalse();
    }

    // ---- T-112: failed Critic batch candidates included in ranker pool ----

    @Test
    void failedCriticBatch_candidatesIncludedInRankerPool() {
        // 20 candidates: batch 1 (ids 1-10) fails, batch 2 (ids 11-20) ACCEPT
        // After T-112, batch-1 candidates (no review) should appear in ranker pool
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            candidates.add(mockCandidate((long) i, "Puenta " + i, i <= 10 ? "ABSURD" : "GRA_SLOW"));
        }
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    if (prompt.contains("ID: 1\n")) {
                        return Mono.error(new LlmPort.LlmCallException("Critic batch 1 failed"));
                    }
                    return Mono.just(acceptAllJson(prompt));
                });

        List<String> rankerSawTexts = new ArrayList<>();
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) rankerSawTexts.add(line);
                    }
                    return Mono.just("{\"ranking\":[]}");
                });

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // Candidates from failed batch (Puenta 1..10) must appear in ranker pool
        boolean sawNoReview = rankerSawTexts.stream().anyMatch(l -> {
            for (int i = 1; i <= 10; i++) {
                if (l.contains("Puenta " + i)) return true;
            }
            return false;
        });
        assertThat(sawNoReview).as("no-review candidates from failed batch in ranker pool").isTrue();
    }

    // ---- T-112: critic-disabled routes through ranker ----

    @Test
    void criticDisabled_wholePoolSentToRanker() {
        WidePipelineOrchestrator orch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, false, false, MAX_COUNT, 2, Integer.MAX_VALUE,
                rankerClient, true, 10, 48, promptLoader);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"),
                mockCandidate(3L, "Puenta C", "ODWROCENIE"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        List<String> rankerSawTexts = new ArrayList<>();
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) rankerSawTexts.add(line);
                    }
                    // Ranker picks Puenta C first
                    String pIdForC = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta C") && line.startsWith("p")) {
                            pIdForC = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForC + "\"]}");
                });

        List<String> resultTexts = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(resultTexts::add))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // All 3 candidates sent to ranker
        assertThat(rankerSawTexts).hasSize(3);
        // Puenta C ranked first by ranker
        assertThat(resultTexts.get(0)).isEqualTo("Puenta C");
        // Critic was not called
        verify(criticClient, never()).call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- T-112: pool trimming with tier priority ----

    @Test
    void poolTrimming_noReviewAndReviseOriginalDropFirst() {
        // poolSize=2, 4 candidates: 1 ACCEPT (tier0, composite 8), 1 REVISE-original (tier1, composite 7),
        // 1 no-review (tier2, composite 0), 1 more ACCEPT (tier0, composite 6)
        // After trimming to 2: should keep both ACCEPT (tier0) candidates
        int poolSize = 2;
        WidePipelineOrchestrator orch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, false, MAX_COUNT, 2, Integer.MAX_VALUE,
                rankerClient, true, 10, poolSize, promptLoader);

        // 2 candidates: id=1 will ACCEPT (composite 8), id=2 will fail (no-review)
        // We use 2 candidates + pool=2 so no trimming actually happens
        // Let's use 4 candidates with batching:
        // ids 1,2 ACCEPT (scores 8,6), id 3 REVISE, id 4 fails (no-review)
        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "ACCEPT-High", "ABSURD"),
                mockCandidate(2L, "ACCEPT-Low", "GRA_SLOW"),
                mockCandidate(3L, "REVISE-Original", "ODWROCENIE"),
                mockCandidate(4L, "NoReview", "ANTYKLIMAKS"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        // Batch 1 (ids 1-3 since batchSize=10 fits all): ACCEPT, ACCEPT, REVISE
        // But we also need id 4 to have no-review: make it a failed batch
        // Actually all 4 fit in one batch → need to fake no-review differently
        // → give id=4 no entry in critic response (omit it from JSON)
        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,\"spojnosc\":8,"
                        + "\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                        + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":6,\"zaskoczenie\":6,\"spojnosc\":6,"
                        + "\"oryginalnosc\":6,\"naturalnosc\":6,\"rytm\":6},"
                        + "\"composite\":6.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"3\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,\"spojnosc\":7,"
                        + "\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REVISE\"}"
                        // id=4 intentionally omitted → no-review
                        + "]}"));

        List<String> rankerSawTexts = new ArrayList<>();
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) rankerSawTexts.add(line);
                    }
                    return Mono.just("{\"ranking\":[]}");
                });

        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // poolSize=2: tier0 ACCEPT-High and ACCEPT-Low survive; REVISE-Original (tier1) and
        // NoReview (tier2) are dropped
        assertThat(rankerSawTexts).hasSize(2);
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("ACCEPT-High"))).isTrue();
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("ACCEPT-Low"))).isTrue();
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("REVISE-Original"))).isFalse();
        assertThat(rankerSawTexts.stream().anyMatch(l -> l.contains("NoReview"))).isFalse();
    }

    // ---- T-112: RankerExecutionOutcome values ----

    @Test
    void rankerDisabled_outcomeIsSkipped() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(false, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        List<GenerationEvent.SelectionMetadata> metadata = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .doOnNext(e -> { if (e instanceof GenerationEvent.SelectionMetadata sm) metadata.add(sm); }))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).rankerOutcome()).isEqualTo("SKIPPED");
    }

    @Test
    void rankerApplied_outcomeIsApplied() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pId = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.startsWith("p") && line.contains(":")) { pId = line.split(":")[0].trim(); break; }
                    }
                    return Mono.just("{\"ranking\":[\"" + pId + "\"]}");
                });

        List<GenerationEvent.SelectionMetadata> metadata = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .doOnNext(e -> { if (e instanceof GenerationEvent.SelectionMetadata sm) metadata.add(sm); }))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).rankerOutcome()).isEqualTo("APPLIED");
        assertThat(metadata.get(0).rankerPoolCount()).isEqualTo(2);
    }

    @Test
    void rankerTransportError_outcomeIsFallbackError() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.error(new LlmPort.LlmCallException("Ranker timed out")));

        List<GenerationEvent.SelectionMetadata> metadata = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .doOnNext(e -> { if (e instanceof GenerationEvent.SelectionMetadata sm) metadata.add(sm); }))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).rankerOutcome()).isEqualTo("FALLBACK_ERROR");
        assertThat(metadata.get(0).rankerPoolCount()).isEqualTo(2);
    }

    @Test
    void rankerEmptyResponse_outcomeIsFallbackEmpty() {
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

        List<GenerationEvent.SelectionMetadata> metadata = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .doOnNext(e -> { if (e instanceof GenerationEvent.SelectionMetadata sm) metadata.add(sm); }))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).rankerOutcome()).isEqualTo("FALLBACK_EMPTY");
    }

    // ---- T-113: rankerScore and rankerPosition fields in AlternateEnding ----

    @Test
    void applyRankerScores_rankedCandidateHasScoreAndPositionInEnding() {
        AlternateEnding endingA = new AlternateEnding("A", 9.0);
        AlternateEnding endingB = new AlternateEnding("B", 2.0);
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingA, "ABSURD", 0);
        WidePipelineOrchestrator.ScoredCandidate b = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingB, "GRA_SLOW", 0);

        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(a, b);
        List<WidePipelineOrchestrator.ScoredCandidate> pool = new ArrayList<>(all);

        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of("1", "0"), Map.of("0", 70, "1", 85));

        WidePipelineOrchestrator.ScoredCandidate resultA = result.stream()
                .filter(c -> c.ending().text().equals("A")).findFirst().orElseThrow();
        WidePipelineOrchestrator.ScoredCandidate resultB = result.stream()
                .filter(c -> c.ending().text().equals("B")).findFirst().orElseThrow();

        // B ranked first (position 1), A ranked second (position 2)
        assertThat(resultB.ending().rankerScore()).isEqualTo(85);
        assertThat(resultB.ending().rankerPosition()).isEqualTo(1);
        assertThat(resultA.ending().rankerScore()).isEqualTo(70);
        assertThat(resultA.ending().rankerPosition()).isEqualTo(2);
    }

    @Test
    void applyRankerScores_outsidePoolCandidateHasNullRankerScoreAndPosition() {
        AlternateEnding endingPool = new AlternateEnding("Pool", 9.0);
        AlternateEnding endingOutside = new AlternateEnding("Outside", 2.0);
        WidePipelineOrchestrator.ScoredCandidate inPool = new WidePipelineOrchestrator.ScoredCandidate(9.0, endingPool, "ABSURD", 0);
        WidePipelineOrchestrator.ScoredCandidate outside = new WidePipelineOrchestrator.ScoredCandidate(2.0, endingOutside, "GRA_SLOW", 0);

        // pool contains only inPool, outside is in allScored but not in pool
        List<WidePipelineOrchestrator.ScoredCandidate> pool = List.of(inPool);
        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(inPool, outside);

        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of("0"), Map.of("0", 80));

        WidePipelineOrchestrator.ScoredCandidate resultOutside = result.stream()
                .filter(c -> c.ending().text().equals("Outside")).findFirst().orElseThrow();

        assertThat(resultOutside.ending().rankerScore()).isNull();
        assertThat(resultOutside.ending().rankerPosition()).isNull();
    }

    @Test
    void applyRankerScores_scoredButNotRankedCandidateHasScoreButNullPosition() {
        AlternateEnding ending = new AlternateEnding("A", 9.0);
        WidePipelineOrchestrator.ScoredCandidate a = new WidePipelineOrchestrator.ScoredCandidate(9.0, ending, "ABSURD", 0);

        List<WidePipelineOrchestrator.ScoredCandidate> all = List.of(a);
        List<WidePipelineOrchestrator.ScoredCandidate> pool = new ArrayList<>(all);

        // "0" is scored but not in ranking list
        List<WidePipelineOrchestrator.ScoredCandidate> result =
                WidePipelineOrchestrator.applyRankerScores(all, pool, List.of(), Map.of("0", 65));

        assertThat(result.get(0).ending().rankerScore()).isEqualTo(65);
        assertThat(result.get(0).ending().rankerPosition()).isNull();
    }

    @Test
    void rankerScoresAndPositions_surfacedInProposedEndings() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A", "ABSURD"),
                mockCandidate(2L, "Puenta B", "GRA_SLOW"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        // Ranker returns v2 format with scores for both p-IDs
        when(rankerClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    java.util.Map<String, String> pIdToText = new java.util.LinkedHashMap<>();
                    for (String line : userMsg.split("\n")) {
                        if (line.matches("p\\d+:.*")) {
                            String[] parts = line.split(":", 2);
                            pIdToText.put(parts[0].trim(), parts[1].trim());
                        }
                    }
                    String[] pIds = pIdToText.keySet().toArray(new String[0]);
                    return Mono.just("{\"scores\":{\"" + pIds[0] + "\":88,\"" + pIds[1] + "\":62},"
                            + "\"ranking\":[\"" + pIds[0] + "\",\"" + pIds[1] + "\"]}");
                });

        List<AlternateEnding> endings = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(GenerationEvent.EndingProposed::ending)
                        .doOnNext(endings::add))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(endings).isNotEmpty();
        // All proposed endings that come from ranked pool candidates have scores set
        for (AlternateEnding e : endings) {
            assertThat(e.rankerScore()).as("rankerScore should be set for pool candidate").isNotNull();
            assertThat(e.rankerPosition()).as("rankerPosition should be set for ranked candidate").isNotNull();
        }
    }

    @Test
    void singleCandidate_outcomeIsSkipped() {
        WidePipelineOrchestrator orch = orchestratorWithRanker(true, 10, 48);

        List<GenerationCandidate> candidates = List.of(mockCandidate(1L, "Puenta A", "ABSURD"));
        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(acceptAllJson((String) inv.getArgument(3))));

        List<GenerationEvent.SelectionMetadata> metadata = new ArrayList<>();
        StepVerifier.create(orch.generate(REQUEST)
                        .doOnNext(e -> { if (e instanceof GenerationEvent.SelectionMetadata sm) metadata.add(sm); }))
                .thenConsumeWhile(ignored -> true)
                .verifyComplete();

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).rankerOutcome()).isEqualTo("SKIPPED");
        verify(rankerClient, never()).call(any(), any(), any(), any(), anyInt(), any());
    }
}
