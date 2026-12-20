package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

class WriterRole {

    static final int MAX_TOKENS = 8000;
    private static final LlmPort.ThinkingConfig THINKING = LlmPort.ThinkingConfig.highEffort();

    static final String SYSTEM_PROMPT =
            "Jesteś wybitnym polskim komikiem, który potrafi dostrzegać nieoczywiste skojarzenia.\n\n"
            + "Dokończ podany żart.\n\n"
            + "Poszukaj różnych pomysłów i wybierz maksymalnie trzy, które mają największy potencjał rozbawienia odbiorcy."
            + " Jeśli w wiadomości podano inną żądaną liczbę propozycji, przyjmij ją jako limit.\n\n"
            + "Jeśli w wiadomości podano mechanizm komediowy, zastosuj go jako dominujący mechanizm we wszystkich propozycjach.\n\n"
            + "Puenta powinna zaskakiwać, ale po jej usłyszeniu wydawać się naturalna i trafna.\n\n"
            + "Szukaj humoru w całym wstępie, a nie tylko w pojedynczych słowach.\n\n"
            + "Preferuj błyskotliwość, naturalność i zwięzłość. Unikaj wymuszonych skojarzeń i przypadkowego absurdu.\n\n"
            + "Nie zmieniaj wstępu.\n"
            + "Nie wyjaśniaj dowcipu.\n"
            + "Nie wymuszaj liczby propozycji.\n\n"
            + "Jeśli odpowiedź zaczyna się od liczebnika (np. Zero, Jedna, Dwie, Zadnej), użyj przypadka gramatycznego wymaganego przez pytanie we wstępie: po Ile X potrzeba/trzeba użyj dopełniacza (Zadnej, Jednej), po Ile X widzisz/masz użyj biernika (Zadna, Jedną, Dwie).\n\n"
            + "Dla każdej zwróconej propozycji podaj w polu technique krótką nazwę zastosowanego mechanizmu komediowego oraz oceń w polu selfScore (skala 1-10) jej potencjał rozbawienia odbiorcy - to kryterium, którego użyłeś przy wyborze najlepszych pomysłów.\n"
            + "Zwróć wynik zgodny ze schematem JSON. Bez komentarzy i dodatkowego formatowania.";

    private final LlmPort client;
    private final PromptLoader.PromptText promptText;

    WriterRole(LlmPort client, PromptLoader promptLoader) {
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
                sb.append(LlmPort.JSON_MAPPER.writeValueAsString(analysis));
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
            String json = LlmPort.extractJson(text);
            JsonNode root = LlmPort.JSON_MAPPER.readTree(json);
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
            throw new LlmPort.LlmCallException("Failed to parse Writer response");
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

    Mono<WriterResponse> generate(AlternateEndingsRequest request,
                                   JokeAnalyzerRole.JokeAnalysis analysis,
                                   WriterParams params) {
        String userMessage = buildParametrizedUserMessage(request, params, analysis);
        int count = params.count();
        return client.call("writer", promptText.version(), promptText.content(), userMessage,
                        MAX_TOKENS, THINKING)
                .map(text -> parseParametrizedResponse(text, count));
    }

    static String buildParametrizedUserMessage(AlternateEndingsRequest request,
                                                WriterParams params,
                                                JokeAnalyzerRole.JokeAnalysis analysis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Wstęp żartu: ").append(request.intro()).append("\n");
        sb.append("Oryginalna puenta: ").append(request.originalEnding()).append("\n\n");
        sb.append("Mechanizm komediowy: ").append(params.mechanism().displayName()).append("\n");
        sb.append("Żądana liczba propozycji: ").append(params.count()).append("\n");
        List<String> blacklist = params.predictableEndings();
        if (blacklist != null && !blacklist.isEmpty()) {
            sb.append("Czarna lista oczywistych puent (unikaj takich zakończeń):\n");
            for (String ending : blacklist) {
                sb.append("- ").append(ending).append("\n");
            }
        }
        sb.append("\nZaproponuj alternatywne puenty zgodnie z instrukcjami. ");
        sb.append("Zwróć wyłącznie JSON w formacie: ");
        sb.append("{\"status\":\"OK\",\"proposals\":[{\"id\":\"w1\",\"text\":\"...\",\"technique\":\"...\",\"selfScore\":<int 1-10>}]} ");
        sb.append("lub {\"status\":\"NO_SUITABLE_PUNCHLINE\",\"proposals\":[]}");
        if (analysis != null) {
            try {
                sb.append("\nAnaliza kontekstu (materiał pomocniczy, nie wiążący):\n");
                sb.append(LlmPort.JSON_MAPPER.writeValueAsString(analysis));
            } catch (Exception ignored) {
                // Serialization of analysis unexpectedly failed — proceed without it
            }
        }
        return sb.toString();
    }

    static WriterResponse parseParametrizedResponse(String text, int count) {
        try {
            String json = LlmPort.extractJson(text);
            JsonNode root = LlmPort.JSON_MAPPER.readTree(json);
            String status = root.path("status").asText();
            List<WriterProposal> rawProposals = new ArrayList<>();
            JsonNode proposalsNode = root.path("proposals");
            if (proposalsNode.isArray()) {
                for (JsonNode p : proposalsNode) {
                    String id = p.path("id").asText();
                    String proposalText = p.path("text").asText();
                    String technique = p.path("technique").asText();
                    int selfScore = p.path("selfScore").asInt(0);
                    if (!id.isBlank() && !proposalText.isBlank() && selfScore >= 1 && selfScore <= 10) {
                        rawProposals.add(new WriterProposal(id, proposalText, technique, selfScore));
                    }
                }
            }
            List<WriterProposal> deduped = deduplicateByText(rawProposals);
            List<WriterProposal> trimmed = count > 0 ? deduped.stream().limit(count).toList() : deduped;
            List<WriterProposal> withServerIds = trimmed.stream()
                    .map(p -> new WriterProposal(UUID.randomUUID().toString(), p.text(), p.technique(), p.selfScore()))
                    .toList();
            return new WriterResponse(status, withServerIds);
        } catch (Exception e) {
            throw new LlmPort.LlmCallException("Failed to parse Writer response");
        }
    }

    static List<WriterProposal> deduplicateByText(List<WriterProposal> proposals) {
        Map<String, WriterProposal> byText = new LinkedHashMap<>();
        for (WriterProposal p : proposals) {
            byText.putIfAbsent(p.text().trim(), p);
        }
        return new ArrayList<>(byText.values());
    }

    enum ComedyMechanism {
        ABSURD("absurd"),
        GRA_SLOW("gra słów"),
        ANTYKLIMAKS("antyklimaks"),
        ODWROCENIE("odwrócenie"),
        HIPERKONKRET("hiperkonkret"),
        CZARNY_HUMOR("czarny humor");

        private final String displayName;

        ComedyMechanism(String displayName) {
            this.displayName = displayName;
        }

        String displayName() {
            return displayName;
        }
    }

    record WriterParams(ComedyMechanism mechanism, int count, List<String> predictableEndings) {}
    record WriterProposal(String id, String text, String technique, int selfScore) {}
    record WriterResponse(String status, List<WriterProposal> proposals) {}
}
