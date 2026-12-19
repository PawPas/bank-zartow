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
                criticClient, doctorClient,
                false, true, false, MAX_COUNT, promptLoader);
    }

    private static GenerationCandidate mockCandidate(long id, String punchline) {
        GenerationCandidate c = mock(GenerationCandidate.class);
        when(c.getId()).thenReturn(id);
        when(c.getPunchline()).thenReturn(punchline);
        when(c.getTechnique()).thenReturn("irony");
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
        when(candidateRepository.findByGenerationId(any())).thenReturn(candidates);
        when(candidateFilter.filterExisting(any(), any())).thenReturn(filterResult);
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
