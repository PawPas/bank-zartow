package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

class RankerRole {

    static final int MAX_TOKENS = 16000;
    private static final LlmPort.ThinkingConfig THINKING = LlmPort.ThinkingConfig.highEffort();

    private final LlmPort client;
    private final PromptLoader.PromptText promptText;

    RankerRole(LlmPort client, PromptLoader promptLoader) {
        this.client = Objects.requireNonNull(client, "client");
        this.promptText = promptLoader.load("ranker");
    }

    String promptVersion() {
        return promptText.version();
    }

    Mono<List<String>> rank(AlternateEndingsRequest request,
                             List<WriterRole.WriterProposal> candidates,
                             int topSize) {
        if (candidates.isEmpty()) {
            return Mono.just(List.of());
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
        sb.append("\nZwróć ranking jako JSON: {\"ranking\":[\"p1\",\"p3\",\"p2\",...]}");

        return client.call("ranker", promptText.version(), promptText.content(), sb.toString(),
                        MAX_TOKENS, THINKING)
                .map(text -> parseRanking(text, pIdToOriginalId, topSize))
                .onErrorResume(e -> Mono.just(List.of()));
    }

    static List<String> parseRanking(String text, Map<String, String> pIdToOriginalId, int topSize) {
        try {
            String json = LlmPort.extractJson(text);
            JsonNode root = LlmPort.JSON_MAPPER.readTree(json);
            JsonNode rankingNode = root.path("ranking");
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
        } catch (Exception e) {
            return List.of();
        }
    }
}
