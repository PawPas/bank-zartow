package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

class RankerRole {

    static final int MAX_TOKENS = 16000;
    private static final LlmPort.ThinkingConfig THINKING = LlmPort.ThinkingConfig.highEffort();

    record RankingResult(List<String> ranking, Map<String, Integer> scores) {}

    private final LlmPort client;
    private final PromptLoader.PromptText promptText;

    RankerRole(LlmPort client, PromptLoader promptLoader) {
        this.client = Objects.requireNonNull(client, "client");
        this.promptText = promptLoader.load("ranker");
    }

    String promptVersion() {
        return promptText.version();
    }

    Mono<RankingResult> rank(AlternateEndingsRequest request,
                              List<WriterRole.WriterProposal> candidates,
                              int topSize) {
        if (candidates.isEmpty()) {
            return Mono.just(new RankingResult(List.of(), Map.of()));
        }

        List<WriterRole.WriterProposal> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled);

        // Map p-ID -> original candidate id
        Map<String, String> pIdToOriginalId = new LinkedHashMap<>();
        for (int i = 0; i < shuffled.size(); i++) {
            pIdToOriginalId.put("p" + (i + 1), shuffled.get(i).id());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Wstęp żartu: ").append(request.intro()).append("\n\n");
        sb.append("Oceń i uszereguj następujące puenty (od najśmieszniejszej do najmniej śmiesznej).\n");
        sb.append("Liczba puent do zwrócenia w rankingu: ").append(topSize).append("\n\n");
        for (int i = 0; i < shuffled.size(); i++) {
            sb.append("p").append(i + 1).append(": ").append(shuffled.get(i).text()).append("\n");
        }
        sb.append("\nZwróć wynik jako JSON: {\"scores\":{\"p1\":62,\"p2\":88,...},\"ranking\":[\"p1\",\"p3\",\"p2\",...]}");

        return client.call("ranker", promptText.version(), promptText.content(), sb.toString(),
                        MAX_TOKENS, THINKING)
                .map(text -> parseResult(text, pIdToOriginalId, topSize));
    }

    static RankingResult parseResult(String text, Map<String, String> pIdToOriginalId, int topSize) {
        try {
            String json = LlmPort.extractJson(text);
            JsonNode root = LlmPort.JSON_MAPPER.readTree(json);

            List<String> ranking = parseRankingNode(root.path("ranking"), pIdToOriginalId, topSize);
            Map<String, Integer> scores = parseScoresNode(root.path("scores"), pIdToOriginalId);

            return new RankingResult(ranking, scores);
        } catch (Exception e) {
            return new RankingResult(List.of(), Map.of());
        }
    }

    private static List<String> parseRankingNode(JsonNode rankingNode,
                                                   Map<String, String> pIdToOriginalId,
                                                   int topSize) {
        if (!rankingNode.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (JsonNode item : rankingNode) {
            String pId = item.asText();
            String originalId = pIdToOriginalId.get(pId);
            if (originalId != null && seen.add(originalId)) {
                result.add(originalId);
                if (result.size() >= topSize) break;
            }
        }
        return List.copyOf(result);
    }

    private static Map<String, Integer> parseScoresNode(JsonNode scoresNode,
                                                          Map<String, String> pIdToOriginalId) {
        if (!scoresNode.isObject()) {
            return Map.of();
        }
        Map<String, Integer> result = new HashMap<>();
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> rawMap =
                (java.util.Map<String, Object>) LlmPort.JSON_MAPPER.convertValue(scoresNode, java.util.Map.class);
        if (rawMap == null) return Map.of();
        for (java.util.Map.Entry<String, Object> entry : rawMap.entrySet()) {
            String pId = entry.getKey();
            String originalId = pIdToOriginalId.get(pId);
            if (originalId == null) continue;
            Object val = entry.getValue();
            if (!(val instanceof Number)) continue;
            int score = Math.max(0, Math.min(100, ((Number) val).intValue()));
            result.put(originalId, score);
        }
        return Map.copyOf(result);
    }

    // Kept for backward compatibility in existing tests
    static List<String> parseRanking(String text, Map<String, String> pIdToOriginalId, int topSize) {
        return parseResult(text, pIdToOriginalId, topSize).ranking();
    }
}
