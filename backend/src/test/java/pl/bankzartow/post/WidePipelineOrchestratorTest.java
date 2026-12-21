package pl.bankzartow.post;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WidePipelineOrchestrator}.
 *
 * <p>All LLM calls are stubbed via mocked {@link LlmPort} instances;
 * WritersRoomService, GenerationCandidateRepository, and DeterministicCandidateFilter
 * are mocked directly.
 */
@ExtendWith(MockitoExtension.class)
class WidePipelineOrchestratorTest {

    @Mock LlmPort analyzerClient;
    @Mock WritersRoomService writersRoom;
    @Mock GenerationCandidateRepository candidateRepository;
    @Mock DeterministicCandidateFilter candidateFilter;
    @Mock GenerationCandidateService generationCandidateService;
    @Mock LlmPort criticClient;
    @Mock LlmPort doctorClient;

    private final PromptLoader promptLoader = new PromptLoader();
    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");
    private static final int MAX_COUNT = 3;

    private WidePipelineOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, false, MAX_COUNT, 1, promptLoader);
    }

    private static GenerationCandidate mockCandidate(long id, String punchline) {
        return mockCandidate(id, punchline, "irony");
    }

    private static GenerationCandidate mockCandidate(long id, String punchline, String technique) {
        GenerationCandidate c = mock(GenerationCandidate.class);
        when(c.getId()).thenReturn(id);
        when(c.getPunchline()).thenReturn(punchline);
        when(c.getTechnique()).thenReturn(technique);
        return c;
    }

    /**
     * Builds a Critic response JSON that ACCEPTs every proposal whose ID appears in
     * the user prompt (the prompt embeds "ID: <id>\n" for each proposal).
     */
    private static String buildAcceptJson(String userPrompt) {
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

    private void stubWritersRoom(List<GenerationCandidate> candidates, FilterResult filterResult) {
        when(writersRoom.run(any(), any(), any(), any()))
                .thenReturn(Mono.just(
                        new WritersRoomService.WritersRoomResult(1, candidates.size())));
        when(candidateRepository.findByGenerationIdOrderByIdAsc(any())).thenReturn(candidates);
        when(candidateFilter.filterExisting(any(), any(), any())).thenReturn(filterResult);
    }

    @Test
    void happyPath_writersRoomCandidatesAreProposed() {
        List<GenerationCandidate> candidates = List.of(
                mockCandidate(1L, "Puenta A"), mockCandidate(2L, "Puenta B"));

        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(
                        "{\"reviews\":["
                        + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,"
                        + "\"spojnosc\":7,\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"},"
                        + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,"
                        + "\"spojnosc\":7,\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                        + "]}"));

        List<String> texts = new ArrayList<>();
        StepVerifier.create(
                orchestrator.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(texts::add))
                .expectNextCount(2)
                .verifyComplete();

        assertThat(texts).containsExactlyInAnyOrder("Puenta A", "Puenta B");
    }

    @Test
    void criticBatching_30CandidatesResultsIn3CriticCalls() {
        List<GenerationCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            candidates.add(mockCandidate(i, "Puenta " + i));
        }

        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildAcceptJson((String) inv.getArgument(3))));

        StepVerifier.create(
                orchestrator.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        verify(criticClient, times(3)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void truncation_48AcceptDecisionsEmitsAtMostMaxCount() {
        List<GenerationCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 48; i++) {
            candidates.add(mockCandidate(i, "Puenta " + i));
        }

        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> Mono.just(buildAcceptJson((String) inv.getArgument(3))));

        List<GenerationEvent> emitted = new ArrayList<>();
        StepVerifier.create(
                orchestrator.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .doOnNext(emitted::add))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        assertThat(emitted).hasSize(MAX_COUNT);
        // 48 candidates / 10 per batch → 5 batches (40 + 8)
        verify(criticClient, times(5)).call(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void doctorRevisedVersionInheritsOriginalMechanism() {
        // Candidate 1: ABSURD mechanism → Critic says REVISE → Doctor creates version A
        // Candidate 2: GRA_SLOW mechanism → Critic says ACCEPT
        // Expected: final SelectionMetadata contains "GRA_SLOW,ABSURD" (or similar, mechanism not "A")
        GenerationCandidate c1 = mockCandidate(1L, "Puenta A", "ABSURD");
        GenerationCandidate c2 = mockCandidate(2L, "Puenta B", "GRA_SLOW");

        WidePipelineOrchestrator doctorOrchestrator = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, true, true, MAX_COUNT, 2, promptLoader);

        stubWritersRoom(List.of(c1, c2), new FilterResult(
                List.of(new FilteredCandidate(c1, null), new FilteredCandidate(c2, null))));

        // Critic1: id "1" → REVISE, id "2" → ACCEPT; Critic2: accept whatever synthetic id comes
        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(3);
                    if (prompt.contains("ID: 1\n")) {
                        // First Critic pass with original proposals
                        return Mono.just(
                                "{\"reviews\":["
                                + "{\"id\":\"1\",\"scores\":{\"potencjal_komediowy\":6,\"zaskoczenie\":6,"
                                + "\"spojnosc\":6,\"oryginalnosc\":6,\"naturalnosc\":6,\"rytm\":6},"
                                + "\"composite\":6.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"REVISE\"},"
                                + "{\"id\":\"2\",\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":8,"
                                + "\"spojnosc\":8,\"oryginalnosc\":8,\"naturalnosc\":8,\"rytm\":8},"
                                + "\"composite\":8.0,\"justification\":\"ok\",\"strongest\":\"s\","
                                + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}"
                                + "]}");
                    }
                    // Critic2 pass with synthetic candidate (id like "1::A")
                    return Mono.just(buildAcceptJson(prompt));
                });

        // Doctor: revises id "1", creates version "A"
        when(doctorClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(
                        "{\"results\":[{\"id\":\"1\",\"status\":\"OK\","
                        + "\"versions\":[{\"variant\":\"A\",\"text\":\"Puenta A zmieniona\"}]}]}"));

        List<GenerationEvent.SelectionMetadata> metadataEvents = new ArrayList<>();
        List<String> texts = new ArrayList<>();

        StepVerifier.create(
                doctorOrchestrator.generate(REQUEST)
                        .doOnNext(e -> {
                            if (e instanceof GenerationEvent.SelectionMetadata sm) {
                                metadataEvents.add(sm);
                            }
                        })
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class)
                        .map(e -> e.ending().text())
                        .doOnNext(texts::add))
                .expectNextCount(3) // T-112: REVISE original also in pool now (tier 1)
                .verifyComplete();

        assertThat(metadataEvents).hasSize(1);
        String mechanisms = metadataEvents.get(0).returnedMechanisms();
        List<String> mechanismTokens = List.of(mechanisms.split(","));
        // Mechanism of Doctor-revised version must be original ("ABSURD"), not variant name ("A")
        assertThat(mechanismTokens).contains("ABSURD");
        assertThat(mechanismTokens).doesNotContain("A"); // "A" is the Doctor variant name, not a mechanism
    }

    // ---- compositeScore propagation tests (T-094) ----

    @Test
    void acceptedCandidateCarriesCompositeScore() {
        // Critic ACCEPTs with uniform scores=7 → Java-computed composite=7.0
        GenerationCandidate c1 = mockCandidate(1L, "Puenta A");

        stubWritersRoom(List.of(c1), new FilterResult(
                List.of(new FilteredCandidate(c1, null))));

        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just(
                        "{\"reviews\":[{\"id\":\"1\","
                        + "\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,"
                        + "\"spojnosc\":7,\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                        + "\"composite\":7.0,\"justification\":\"ok\",\"strongest\":\"s\","
                        + "\"weaknesses\":\"w\",\"suggestions\":\"s\",\"decision\":\"ACCEPT\"}]}"));

        StepVerifier.create(
                orchestrator.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class))
                .consumeNextWith(ep -> assertThat(ep.ending().compositeScore()).isEqualTo(7.0))
                .verifyComplete();
    }

    @Test
    void criticDisabledProposalHasNullCompositeScore() {
        WidePipelineOrchestrator noCriticOrch = new WidePipelineOrchestrator(
                analyzerClient, writersRoom, candidateRepository, candidateFilter,
                generationCandidateService, criticClient, doctorClient,
                false, false, false, MAX_COUNT, 1, promptLoader);

        GenerationCandidate c1 = mockCandidate(1L, "Puenta bez krytyka");
        stubWritersRoom(List.of(c1), new FilterResult(
                List.of(new FilteredCandidate(c1, null))));

        StepVerifier.create(
                noCriticOrch.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .cast(GenerationEvent.EndingProposed.class))
                .consumeNextWith(ep -> assertThat(ep.ending().compositeScore()).isNull())
                .verifyComplete();
    }

    @Test
    void oneFailedCriticBatchDoesNotSinkTheWholeGeneration() {
        // Regression test for a production incident: 2 Critic batches, one of them
        // (timeout/parse error/etc.) failed and the whole generation errored out with
        // zero candidates, even though the other batch succeeded.
        List<GenerationCandidate> candidates = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            candidates.add(mockCandidate(i, "Puenta " + i));
        }

        stubWritersRoom(candidates, new FilterResult(
                candidates.stream().map(c -> new FilteredCandidate(c, null)).toList()));

        // Batch 1 (ids 1-10) fails; batch 2 (ids 11-20) succeeds with ACCEPT for all.
        when(criticClient.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userPrompt = inv.getArgument(3);
                    if (userPrompt.contains("ID: 1\n")) {
                        return Mono.error(new LlmPort.LlmCallException("Critic batch 1 timed out"));
                    }
                    return Mono.just(buildAcceptJson(userPrompt));
                });

        List<GenerationEvent> emitted = new ArrayList<>();
        StepVerifier.create(
                orchestrator.generate(REQUEST)
                        .filter(e -> e instanceof GenerationEvent.EndingProposed)
                        .doOnNext(emitted::add))
                .expectNextCount(MAX_COUNT)
                .verifyComplete();

        // Generation succeeds using only the surviving batch's candidates, capped at maxCount —
        // it must NOT error out with zero candidates just because one batch failed.
        assertThat(emitted).hasSize(MAX_COUNT);
        verify(criticClient, times(2)).call(any(), any(), any(), any(), anyInt(), any());
    }
}
