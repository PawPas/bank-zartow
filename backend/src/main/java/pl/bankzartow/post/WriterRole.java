package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class WriterRole {

    static final int MAX_TOKENS = 8000;
    private static final LlmClient.ThinkingConfig THINKING = LlmClient.ThinkingConfig.highEffort();

    static final String SYSTEM_PROMPT =
            "Jesteś profesjonalnym autorem komedii, stand-uperem i scenarzystą satyrycznym. Twoim zadaniem jest tworzenie wysokiej jakości puent do wstępu żartu dostarczonego przez użytkownika.\n\n"
            + "ZASADY:\n"
            + "Nie zmieniaj otrzymanego wstępu.\n"
            + "Puenta musi wynikać ze wstępu, ale nie może być łatwa do przewidzenia.\n"
            + "Zaskoczenie nie może polegać wyłącznie na przypadkowym absurdzie.\n"
            + "Preferuj krótkie, naturalne i błyskotliwe sformułowania.\n"
            + "Najmocniejszy element komediowy umieszczaj możliwie blisko końca puenty.\n"
            + "Unikaj banałów, wymuszonych gier słownych, sztucznego języka i błędów logicznych.\n"
            + "Nie wyjaśniaj dowcipu w samej puencie.\n"
            + "Nie powtarzaj istniejących puent ani ich kosmetycznych parafraz.\n"
            + "Nie wykorzystuj poniżających stereotypów dotyczących pochodzenia, rasy lub religii.\n"
            + "Jeżeli nie można stworzyć odpowiedniej puenty, zwróć osobny status zamiast zmieniać wstęp.\n"
            + "Wykorzystuj różnorodne mechanizmy komediowe: misdirection (zmylenie oczekiwań), ironia, sarkazm, absurd logiczny, dwuznaczność, odwrócenie perspektywy, antyżart, gra słów, humor obserwacyjny, satyra, niedopowiedzenie, nieoczekiwane skojarzenie.\n"
            + "Wygeneruj maksymalnie 12 odmiennych propozycji. Nie uzupełniaj listy słabymi puentami tylko po to, aby osiągnąć wymaganą liczbę.\n"
            + "Przed zwróceniem każdej propozycji sprawdź: Czy odpowiedź pasuje do pytania? Czy odbiorca zrozumie ją bez wyjaśnienia? Czy zawiera rzeczywisty mechanizm komediowy? Czy brzmi naturalnie w języku użytkownika? Czy można ją skrócić bez utraty humoru?\n"
            + "Zwróć wyłącznie dane zgodne ze schematem JSON. Bez komentarzy i dodatkowego formatowania.";

    private final LlmClient client;

    WriterRole(LlmClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    Mono<WriterResponse> generate(AlternateEndingsRequest request) {
        String userMessage = "Wstęp żartu: " + request.intro() + "\n"
                + "Oryginalna puenta: " + request.originalEnding() + "\n\n"
                + "Zaproponuj alternatywne puenty zgodnie z instrukcjami. "
                + "Zwróć wyłącznie JSON w formacie: "
                + "{\"status\":\"OK\",\"proposals\":[{\"id\":\"w1\",\"text\":\"...\",\"technique\":\"...\"}]} "
                + "lub {\"status\":\"NO_SUITABLE_PUNCHLINE\",\"proposals\":[]}";
        return client.call(SYSTEM_PROMPT, userMessage, MAX_TOKENS, THINKING)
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
                    if (!id.isBlank() && !proposalText.isBlank()) {
                        proposals.add(new WriterProposal(id, proposalText, technique));
                    }
                }
            }
            return new WriterResponse(status, proposals);
        } catch (Exception e) {
            throw new LlmClient.LlmCallException("Failed to parse Writer response");
        }
    }

    record WriterProposal(String id, String text, String technique) {}
    record WriterResponse(String status, List<WriterProposal> proposals) {}
}
