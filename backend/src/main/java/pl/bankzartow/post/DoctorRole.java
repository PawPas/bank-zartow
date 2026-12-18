package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class DoctorRole {

    // 14000 (was 7000): raised alongside CriticRole's limit after a production
    // max_tokens incident — Doctor also uses thinking=highEffort and can batch
    // several REVISE items (each up to 3 versions), so it needs similar headroom.
    static final int MAX_TOKENS = 14000;
    private static final LlmClient.ThinkingConfig THINKING = LlmClient.ThinkingConfig.highEffort();

    static final String SYSTEM_PROMPT =
            "Jesteś specjalistą od poprawiania materiałów komediowych (comedy script doctor). Otrzymujesz: oryginalny wstęp żartu, aktualną puentę, recenzję krytyka, historię poprzednich prób. Twoim zadaniem jest znaczące podniesienie jakości komediowej puenty.\n"
            + "Zachowaj najmocniejsze elementy oryginału. Wyeliminuj problemy wskazane przez recenzenta.\n"
            + "Przygotuj maksymalnie 3 wersje: Wersję krótszą i bardziej dynamiczną. Wersję z mocniejszym zaskoczeniem. Wersję wykorzystującą inny mechanizm komediowy, jeżeli pierwotny jest słaby.\n"
            + "Nie zmieniaj wstępu. Nie ograniczaj się do zmiany synonimów. Nie wydłużaj żartu bez wyraźnego powodu. Nie powtarzaj wcześniej odrzuconych propozycji.\n"
            + "Jeżeli żart nie rokuje, zwróć status DISCARD.\n"
            + "Zwróć wyłącznie dane zgodne ze schematem JSON.";

    private final LlmClient client;
    private final PromptLoader.PromptText promptText;

    DoctorRole(LlmClient client, PromptLoader promptLoader) {
        this.client = Objects.requireNonNull(client, "client");
        this.promptText = promptLoader.load("doctor");
    }

    /**
     * Revises all REVISE proposals in a single LLM call (batched).
     * Decision: batching saves API calls vs. one call per REVISE proposal.
     * The user message lists each proposal+review; the response is {"results":[...]}.
     */
    Mono<List<DoctorResult>> reviseAll(AlternateEndingsRequest request,
                                        List<ReviseItem> items,
                                        JokeAnalyzerRole.JokeAnalysis analysis) {
        if (items.isEmpty()) {
            return Mono.just(List.of());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Wstęp żartu: ").append(request.intro()).append("\n\n");
        sb.append("Popraw następujące puenty (każdą niezależnie):\n\n");
        for (ReviseItem item : items) {
            sb.append("ID: ").append(item.proposalId()).append("\n");
            sb.append("Puenta: ").append(item.proposalText()).append("\n");
            sb.append("Recenzja krytyka:\n");
            sb.append("  Uzasadnienie: ").append(item.review().justification()).append("\n");
            sb.append("  Słabości: ").append(item.review().weaknesses()).append("\n");
            sb.append("  Sugestie: ").append(item.review().suggestions()).append("\n\n");
        }
        sb.append("Zwróć wyniki jako JSON: {\"results\":[{\"status\":\"OK|DISCARD\","
                + "\"id\":\"w1\",\"versions\":[{\"variant\":\"shorter|stronger_surprise|different_mechanism\","
                + "\"text\":\"...\"}]}]}");
        if (analysis != null) {
            try {
                sb.append("\nAnaliza kontekstu (materiał pomocniczy, nie wiążący):\n");
                sb.append(LlmClient.JSON_MAPPER.writeValueAsString(analysis));
            } catch (Exception ignored) {
                // Serialization of analysis unexpectedly failed — proceed without it
            }
        }
        return client.call("doctor", promptText.version(), promptText.content(), sb.toString(),
                        MAX_TOKENS, THINKING)
                .map(DoctorRole::parseBatchedResponse);
    }

    static List<DoctorResult> parseBatchedResponse(String text) {
        try {
            String json = LlmClient.extractJson(text);
            JsonNode root = LlmClient.JSON_MAPPER.readTree(json);
            List<DoctorResult> results = new ArrayList<>();
            JsonNode resultsNode = root.path("results");
            if (resultsNode.isArray()) {
                for (JsonNode r : resultsNode) {
                    String status = r.path("status").asText();
                    String id = r.path("id").asText();
                    List<DoctorVersion> versions = new ArrayList<>();
                    JsonNode versionsNode = r.path("versions");
                    if (versionsNode.isArray()) {
                        for (JsonNode v : versionsNode) {
                            versions.add(new DoctorVersion(
                                    v.path("variant").asText(),
                                    v.path("text").asText()));
                        }
                    }
                    results.add(new DoctorResult(status, id, versions));
                }
            }
            return results;
        } catch (Exception e) {
            throw new LlmClient.LlmCallException("Failed to parse Doctor response");
        }
    }

    record ReviseItem(String proposalId, String proposalText, CriticRole.CriticReview review) {}
    record DoctorVersion(String variant, String text) {}
    record DoctorResult(String status, String id, List<DoctorVersion> versions) {}
}
