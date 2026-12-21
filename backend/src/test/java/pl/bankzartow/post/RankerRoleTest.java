package pl.bankzartow.post;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RankerRoleTest {

    @Mock LlmPort client;

    private RankerRole ranker;
    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");

    @BeforeEach
    void setUp() {
        ranker = new RankerRole(client, new PromptLoader());
    }

    // ---- promptVersion ----

    @Test
    void promptVersionIsRankerV2() {
        assertThat(ranker.promptVersion()).isEqualTo("ranker/v2");
    }

    // ---- prompt content checks ----

    @Test
    void promptDoesNotContainTechniqueOrAuthorOrCriticScores() {
        PromptLoader.PromptText loaded = new PromptLoader().load("ranker");
        String content = loaded.content();
        assertThat(content).doesNotContainIgnoringCase("technik");
        assertThat(content).doesNotContainIgnoringCase("autor");
        assertThat(content).doesNotContainIgnoringCase("Critic");
        assertThat(content).doesNotContainIgnoringCase("composite");
        assertThat(content).doesNotContainIgnoringCase("potencjal");
        assertThat(content).doesNotContainIgnoringCase("zaskoczenie");
    }

    @Test
    void promptContainsVariantRule() {
        PromptLoader.PromptText loaded = new PromptLoader().load("ranker");
        assertThat(loaded.content()).contains("REGUŁA WARIANTÓW");
    }

    @Test
    void promptMentionsNumberOfPunchlinesComeFromMessage() {
        PromptLoader.PromptText loaded = new PromptLoader().load("ranker");
        assertThat(loaded.content()).contains("wiadomości");
    }

    // ---- parseRanking: happy path ----

    @Test
    void parseRanking_returnsOriginalIdsInRankedOrder() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");
        pIdMap.put("p2", "id-B");
        pIdMap.put("p3", "id-C");

        List<String> result = RankerRole.parseRanking(
                "{\"ranking\":[\"p3\",\"p1\",\"p2\"]}", pIdMap, 3);

        assertThat(result).containsExactly("id-C", "id-A", "id-B");
    }

    @Test
    void parseRanking_longerThanTopSizeIsTrimmed() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");
        pIdMap.put("p2", "id-B");
        pIdMap.put("p3", "id-C");

        List<String> result = RankerRole.parseRanking(
                "{\"ranking\":[\"p3\",\"p1\",\"p2\"]}", pIdMap, 2);

        assertThat(result).containsExactly("id-C", "id-A");
    }

    @Test
    void parseRanking_shorterThanTopSizeIsAccepted() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");
        pIdMap.put("p2", "id-B");
        pIdMap.put("p3", "id-C");

        List<String> result = RankerRole.parseRanking(
                "{\"ranking\":[\"p2\"]}", pIdMap, 3);

        assertThat(result).containsExactly("id-B");
    }

    @Test
    void parseRanking_unknownPIdIsIgnored() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");
        pIdMap.put("p2", "id-B");

        List<String> result = RankerRole.parseRanking(
                "{\"ranking\":[\"p99\",\"p1\",\"p2\"]}", pIdMap, 3);

        assertThat(result).containsExactly("id-A", "id-B");
    }

    @Test
    void parseRanking_duplicatePIdCountsFirstOccurrenceOnly() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");
        pIdMap.put("p2", "id-B");

        List<String> result = RankerRole.parseRanking(
                "{\"ranking\":[\"p1\",\"p2\",\"p1\"]}", pIdMap, 3);

        assertThat(result).containsExactly("id-A", "id-B");
    }

    @Test
    void parseRanking_emptyRankingArrayReturnsEmptyList() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");

        List<String> result = RankerRole.parseRanking("{\"ranking\":[]}", pIdMap, 3);

        assertThat(result).isEmpty();
    }

    @Test
    void parseRanking_invalidJsonReturnsEmptyList() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");

        List<String> result = RankerRole.parseRanking("not json at all", pIdMap, 3);

        assertThat(result).isEmpty();
    }

    @Test
    void parseRanking_missingRankingFieldReturnsEmptyList() {
        Map<String, String> pIdMap = new LinkedHashMap<>();
        pIdMap.put("p1", "id-A");

        List<String> result = RankerRole.parseRanking("{\"other\":[]}", pIdMap, 3);

        assertThat(result).isEmpty();
    }

    // ---- rank(): LLM call integration ----

    @Test
    void rank_correctAnswerReturnsOriginalIdsInOrder() {
        List<WriterRole.WriterProposal> candidates = List.of(
                new WriterRole.WriterProposal("orig-1", "Puenta A", "ABSURD", 8),
                new WriterRole.WriterProposal("orig-2", "Puenta B", "GRA_SLOW", 8),
                new WriterRole.WriterProposal("orig-3", "Puenta C", "ODWROCENIE", 8));

        when(client.call(eq("ranker"), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    // Figure out which pId corresponds to orig-3 (highest rank)
                    // The order is shuffled, so we need to parse the user message
                    // to find which pId maps to which original text, then return
                    // a ranking that puts "Puenta C" first.
                    String[] lines = userMsg.split("\n");
                    String pIdForC = null, pIdForA = null;
                    for (String line : lines) {
                        if (line.contains("Puenta C") && line.startsWith("p")) {
                            pIdForC = line.split(":")[0].trim();
                        }
                        if (line.contains("Puenta A") && line.startsWith("p")) {
                            pIdForA = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForC + "\",\"" + pIdForA + "\"]}");
                });

        StepVerifier.create(ranker.rank(REQUEST, candidates, 2))
                .consumeNextWith(result -> {
                    assertThat(result.ranking()).hasSize(2);
                    assertThat(result.ranking().get(0)).isEqualTo("orig-3");
                    assertThat(result.ranking().get(1)).isEqualTo("orig-1");
                })
                .verifyComplete();
    }

    @Test
    void rank_differentPresentationOrderGivesSameResultForSameRankerAnswer() {
        List<WriterRole.WriterProposal> candidates = List.of(
                new WriterRole.WriterProposal("orig-1", "Puenta A", "ABSURD", 8),
                new WriterRole.WriterProposal("orig-2", "Puenta B", "GRA_SLOW", 8));

        // The ranker always puts "Puenta B" first regardless of presentation order
        when(client.call(eq("ranker"), anyString(), anyString(), anyString(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    String pIdForB = null;
                    for (String line : userMsg.split("\n")) {
                        if (line.contains("Puenta B") && line.startsWith("p")) {
                            pIdForB = line.split(":")[0].trim();
                        }
                    }
                    return Mono.just("{\"ranking\":[\"" + pIdForB + "\"]}");
                });

        // Run multiple times to exercise different shuffle orders
        for (int i = 0; i < 5; i++) {
            StepVerifier.create(ranker.rank(REQUEST, candidates, 1))
                    .consumeNextWith(result -> assertThat(result.ranking().get(0)).isEqualTo("orig-2"))
                    .verifyComplete();
        }
    }

    @Test
    void rank_llmPortErrorPropagatesException() {
        when(client.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.error(new LlmPort.LlmCallException("timeout")));

        StepVerifier.create(ranker.rank(REQUEST,
                List.of(new WriterRole.WriterProposal("x", "text", "ABSURD", 8),
                        new WriterRole.WriterProposal("y", "text2", "GRA_SLOW", 8)),
                5))
                .expectError(LlmPort.LlmCallException.class)
                .verify();
    }

    @Test
    void rank_invalidJsonResponseReturnsEmptyList() {
        when(client.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("not json"));

        StepVerifier.create(ranker.rank(REQUEST,
                List.of(new WriterRole.WriterProposal("x", "text", "ABSURD", 8),
                        new WriterRole.WriterProposal("y", "text2", "GRA_SLOW", 8)),
                5))
                .consumeNextWith(result -> assertThat(result.ranking()).isEmpty())
                .verifyComplete();
    }

    @Test
    void rank_emptyListResponseReturnsEmptyList() {
        when(client.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"ranking\":[]}"));

        StepVerifier.create(ranker.rank(REQUEST,
                List.of(new WriterRole.WriterProposal("x", "text", "ABSURD", 8),
                        new WriterRole.WriterProposal("y", "text2", "GRA_SLOW", 8)),
                5))
                .consumeNextWith(result -> assertThat(result.ranking()).isEmpty())
                .verifyComplete();
    }

    @Test
    void rank_emptyCandidateListReturnsEmptyListWithoutCallingLlm() {
        StepVerifier.create(ranker.rank(REQUEST, List.of(), 5))
                .consumeNextWith(result -> assertThat(result.ranking()).isEmpty())
                .verifyComplete();

        // No LLM call when candidates list is empty
        verify(client, org.mockito.Mockito.never())
                .call(any(), any(), any(), any(), anyInt(), any());
    }

    // ---- parseResult: v2 format (scores + ranking) ----

    @Test
    void parseResult_v2FormatExtractsBothScoresAndRanking() {
        Map<String, String> pIdMap = Map.of("p1", "id-A", "p2", "id-B", "p3", "id-C");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p1\":62,\"p2\":88,\"p3\":41},\"ranking\":[\"p2\",\"p1\",\"p3\"]}",
                pIdMap, 3);

        assertThat(result.ranking()).containsExactly("id-B", "id-A", "id-C");
        assertThat(result.scores()).containsEntry("id-A", 62)
                .containsEntry("id-B", 88)
                .containsEntry("id-C", 41);
    }

    @Test
    void parseResult_scoreClamped_aboveMax() {
        Map<String, String> pIdMap = Map.of("p1", "id-A");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p1\":110},\"ranking\":[\"p1\"]}", pIdMap, 1);

        assertThat(result.scores().get("id-A")).isEqualTo(100);
    }

    @Test
    void parseResult_scoreClamped_belowMin() {
        Map<String, String> pIdMap = Map.of("p1", "id-A");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p1\":-5},\"ranking\":[\"p1\"]}", pIdMap, 1);

        assertThat(result.scores().get("id-A")).isEqualTo(0);
    }

    @Test
    void parseResult_missingScores_rankingStillWorksAndScoresEmpty() {
        Map<String, String> pIdMap = Map.of("p1", "id-A", "p2", "id-B");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"ranking\":[\"p2\",\"p1\"]}", pIdMap, 2);

        assertThat(result.ranking()).containsExactly("id-B", "id-A");
        assertThat(result.scores()).isEmpty();
    }

    @Test
    void parseResult_missingRanking_scoresStillReturnedAndRankingEmpty() {
        Map<String, String> pIdMap = Map.of("p1", "id-A", "p2", "id-B");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p1\":70,\"p2\":55}}", pIdMap, 2);

        assertThat(result.ranking()).isEmpty();
        assertThat(result.scores()).containsEntry("id-A", 70).containsEntry("id-B", 55);
    }

    @Test
    void parseResult_nonNumericScore_entryOmitted() {
        Map<String, String> pIdMap = Map.of("p1", "id-A", "p2", "id-B");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p1\":\"banana\",\"p2\":42},\"ranking\":[\"p2\"]}",
                pIdMap, 1);

        assertThat(result.scores()).doesNotContainKey("id-A");
        assertThat(result.scores()).containsEntry("id-B", 42);
    }

    @Test
    void parseResult_unknownPIdInScores_ignored() {
        Map<String, String> pIdMap = Map.of("p1", "id-A");

        RankerRole.RankingResult result = RankerRole.parseResult(
                "{\"scores\":{\"p99\":60,\"p1\":80},\"ranking\":[\"p1\"]}", pIdMap, 1);

        assertThat(result.scores()).containsOnlyKeys("id-A");
        assertThat(result.scores().get("id-A")).isEqualTo(80);
    }

    @Test
    void rank_messageContainsTopSizeCount() {
        when(client.call(any(), any(), any(), any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    String userMsg = inv.getArgument(3);
                    assertThat(userMsg).contains("3");
                    return Mono.just("{\"ranking\":[]}");
                });

        StepVerifier.create(ranker.rank(REQUEST,
                List.of(new WriterRole.WriterProposal("x", "text", "ABSURD", 8),
                        new WriterRole.WriterProposal("y", "text2", "GRA_SLOW", 8)),
                3))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void rank_usesThinkingEnabled() {
        when(client.call(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(Mono.just("{\"ranking\":[]}"));

        ranker.rank(REQUEST,
                List.of(new WriterRole.WriterProposal("x", "text", "ABSURD", 8),
                        new WriterRole.WriterProposal("y", "text2", "GRA_SLOW", 8)),
                5).block();

        verify(client).call(anyString(), anyString(), anyString(), anyString(), anyInt(),
                eq(LlmPort.ThinkingConfig.highEffort()));
    }
}
