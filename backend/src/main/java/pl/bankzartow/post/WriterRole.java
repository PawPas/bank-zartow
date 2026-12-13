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
            + "Każda propozycja MUSI używać innego mechanizmu komediowego z listy - żadne dwie propozycje nie mogą mieć tej samej wartości technique. Jeśli nie potrafisz znaleźć 10 różnych mechanizmów dla tego wstępu, zwróć mniej propozycji, ale każda z unikalną techniką.\n"
            + "Wygeneruj maksymalnie 10 odmiennych propozycji.\n"
            + "Przed zwróceniem każdej propozycji sprawdź pięć pytań: 1) Czy puenta pasuje do wstępu? 2) Czy odbiorca zrozumie ją bez wyjaśnienia? 3) Czy zawiera rzeczywisty mechanizm komediowy? 4) Czy brzmi naturalnie po polsku? 5) Czy można ją skrócić bez utraty humoru?\n"
            + "Oceń każdą propozycję w skali 1-10 używając powyższych pytań jako kryteriów i zapisz wynik w polu selfScore. Zwróć TYLKO propozycje z selfScore 7 lub wyższym - nie dołączaj słabszych tylko by uzupełnić listę.\n"
            + "Zwróć wyłącznie dane zgodne ze schematem JSON. Bez komentarzy i dodatkowego formatowania.\n\n"
            + "PRZYKŁADY KALIBRACJI:\n"
            + "PRZYKŁAD 1:\n"
            + "Wstęp: 'Mój kot od tygodnia ignoruje swoją nową, drogą zabawkę.'\n"
            + "Dobra puenta: 'Spędził go cały dzień w pudełku, w którym ją przynieśli.' (czemu działa: odwrócenie perspektywy + humor obserwacyjny - zaskakuje konkretnym szczegółem zamiast ogólnikiem, mocny element na końcu)\n"
            + "Słaba puenta: 'Bo koty są trudne i robią co chcą.' (czemu nie działa: przewidywalna, nie zaskakuje, to ogólnik bez mechanizmu komediowego)\n\n"
            + "PRZYKŁAD 2:\n"
            + "Wstęp: 'Mój szef powiedział, że docenia inicjatywę i że zawsze mogę przyjść z nowym pomysłem.'\n"
            + "Dobra puenta: 'Przyszedłem następnego dnia. Teraz mam dwa projekty więcej.' (czemu działa: misdirection - obiecuje nagrodzenie inicjatywy, dostarcza karę; zwięzłe, mocny twist na końcu)\n"
            + "Słaba puenta: 'Ale nie słuchał moich pomysłów, bo szefowie są tacy.' (czemu nie działa: przewidywalny stereotyp, brak konkretnej niespodzianki)\n\n"
            + "PRZYKŁAD 3:\n"
            + "Wstęp: 'W prognozie pogody powiedzieli: możliwe opady. Zabrałem parasol.'\n"
            + "Dobra puenta: 'Słońce świeciło przez cały dzień. Zdążyłem przemoknąć wracając po niego do auta.' (czemu działa: nieoczekiwane skojarzenie - parasol jako problem, nie rozwiązanie; konkretny obrazek)\n"
            + "Słaba puenta: 'I oczywiście nie padało, bo taka jest pogoda.' (czemu nie działa: za ogólna, za przewidywalna, brak konkretnego zwrotu)";

    private final LlmClient client;

    WriterRole(LlmClient client) {
        this.client = Objects.requireNonNull(client, "client");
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
        return client.call(SYSTEM_PROMPT, sb.toString(), MAX_TOKENS, THINKING)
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
                    if (!id.isBlank() && !proposalText.isBlank() && selfScore >= 7) {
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
