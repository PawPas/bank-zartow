package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

class WriterRole {

    static final int MAX_TOKENS = 8000;
    private static final LlmClient.ThinkingConfig THINKING = LlmClient.ThinkingConfig.highEffort();

    static final String SYSTEM_PROMPT =
            "Jesteś wybitnym polskim komikiem, który potrafi dostrzegać nieoczywiste skojarzenia.\n\n"
            + "Dokończ podany żart.\n\n"
            + "Poszukaj różnych pomysłów i wybierz maksymalnie trzy, które mają największy potencjał rozbawienia odbiorcy.\n\n"
            + "Puenta powinna zaskakiwać, ale po jej usłyszeniu wydawać się naturalna i trafna.\n\n"
            + "Szukaj humoru w całym wstępie, a nie tylko w pojedynczych słowach.\n\n"
            + "Preferuj błyskotliwość, naturalność i zwięzłość. Unikaj wymuszonych skojarzeń i przypadkowego absurdu.\n\n"
            + "Nie zmieniaj wstępu.\n"
            + "Nie wyjaśniaj dowcipu.\n"
            + "Nie wymuszaj liczby propozycji.\n\n"
            + "Dla każdej zwróconej propozycji podaj w polu technique krótką nazwę zastosowanego mechanizmu komediowego oraz oceń w polu selfScore (skala 1-10) jej potencjał rozbawienia odbiorcy - to kryterium, którego użyłeś przy wyborze maksymalnie trzech najlepszych pomysłów.\n"
            + "Zwróć wynik zgodny ze schematem JSON. Bez komentarzy i dodatkowego formatowania.";

    private final LlmClient client;
    private final PromptLoader.PromptText promptText;

    WriterRole(LlmClient client, PromptLoader promptLoader) {
        this.client = Objects.requireNonNull(client, "client");
        this.promptText = promptLoader.load("writer");
    }

    String promptVersion() {
        return promptText.version();
    }

    Mono<WriterResponse> generate(AlternateEndingsRequest request,
                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Wstęp żartu: ").append(request.intro()).append("\n");
        sb.append("Oryginalna puenta: ").append(request.originalEnding()).append("\n\n");
        sb.append("Zaproponuj alternatywne puenty zgodnie z instrukcjami. ");
        sb.append("Zwróć wyłącznie JSON w formacie: ");
        sb.append("{\"status\":\"OK\",\"proposals\":[{\"id\":\"w1\",\"text\":\"...\",\"technique\":\"...\",\"selfScore\":<int 1-10>}]} ");
        sb.append("lub {\"status\":\"NO_SUITABLE_PUNCHLINE\",\"proposals\":[]}");
        if (analysis != null) {
            try {
                sb.append("\nAnaliza kontekstu (materiał pomocniczy, nie wiążący):\n");
                sb.append(LlmClient.JSON_MAPPER.writeValueAsString(analysis));
            } catch (Exception ignored) {
                // Serialization of analysis unexpectedly failed — proceed without it
            }
        }
        return client.call("writer", promptText.version(), promptText.content(), sb.toString(),
                        MAX_TOKENS, THINKING)
                .map(WriterRole::parseResponse);
    }

    static WriterResponse parseResponse(String text) {
        try {
            String json = LlmClient.extractJson(text);
            JsonNode root = LlmClient.JSON_MAPPER.readTree(json);
            String status = root.path("status").asText();
            List<WriterProposal> proposals = new ArrayList<>();
            JsonNode proposalsNode = root.path("proposals");
            if (proposalsNode.isArray()) {
                for (JsonNode p : proposalsNode) {
                    String id = p.path("id").asText();
                    String proposalText = p.path("text").asText();
                    String technique = p.path("technique").asText();
                    int selfScore = p.path("selfScore").asInt(0);
                    // Writer already self-selects its best <=3 ideas (T-036 prompt); a Java-side
                    // selfScore>=7 quality cutoff on top of that silently discarded proposals
                    // the model had already judged good enough to pick (e.g. a score-6 3rd
                    // choice never reached Critic — the human-visible "only two punchlines"
                    // bug was this filter, not Critic rejecting anything). Keep only a basic
                    // sanity bound on the declared 1-10 scale; no quality threshold here.
                    if (!id.isBlank() && !proposalText.isBlank() && selfScore >= 1 && selfScore <= 10) {
                        proposals.add(new WriterProposal(id, proposalText, technique, selfScore));
                    }
                }
            }
            return new WriterResponse(status, deduplicateByTechnique(proposals));
        } catch (Exception e) {
            throw new LlmClient.LlmCallException("Failed to parse Writer response");
        }
    }

    static List<WriterProposal> deduplicateByTechnique(List<WriterProposal> proposals) {
        Map<String, WriterProposal> bestByTechnique = new LinkedHashMap<>();
        for (WriterProposal p : proposals) {
            String key = p.technique().trim().toLowerCase();
            WriterProposal existing = bestByTechnique.get(key);
            if (existing == null || p.selfScore() > existing.selfScore()) {
                bestByTechnique.put(key, p);
            }
        }
        return new ArrayList<>(bestByTechnique.values());
    }

    record WriterProposal(String id, String text, String technique, int selfScore) {}
    record WriterResponse(String status, List<WriterProposal> proposals) {}
}
