package pl.bankzartow.post;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class CriticRole {

    private static final double W_POTENCJAL    = 30.0;
    private static final double W_ZASKOCZENIE  = 20.0;
    private static final double W_SPOJNOSC     = 15.0;
    private static final double W_ORYGINALNOSC = 15.0;
    private static final double W_NATURALNOSC  = 10.0;
    private static final double W_RYTM         = 10.0;
    private static final double WEIGHT_SUM     = 100.0;

    // Thinking disabled for Critic: evaluation is deterministic, not creative.
    // Saves latency and cost compared to Writer/Doctor (effort=high).
    // 10000 (was 4000): a production incident showed the model hitting
    // stop_reason=max_tokens — up to 12 reviews, each with 6 scores plus four
    // free-text fields (justification/strongest/weaknesses/suggestions), can
    // exceed 4000 output tokens even without thinking overhead.
    static final int MAX_TOKENS = 10000;
    private static final LlmPort.ThinkingConfig THINKING = LlmPort.ThinkingConfig.disabled();

    static final String SYSTEM_PROMPT =
            "Jesteś wymagającym krytykiem komediowym, redaktorem humoru i konsultantem stand-upu. Oceniasz żarty napisane przez innych autorów. Twoim zadaniem nie jest chwalenie autora, lecz eliminowanie słabego humoru. Oceniaj każdą puentę niezależnie, w kontekście dostarczonego wstępu.\n\n"
            + "KRYTERIA OCENY:\n"
            + "Potencjał komediowy: 30%\n"
            + "Element zaskoczenia: 20%\n"
            + "Spójność ze wstępem: 15%\n"
            + "Oryginalność: 15%\n"
            + "Naturalność językowa: 10%\n"
            + "Rytm i zwięzłość: 10%\n"
            + "Każde kryterium oceniaj w skali 0–10.\n\n"
            + "KALIBRACJA OCEN:\n"
            + "0–2: Brak działającego mechanizmu komediowego.\n"
            + "3–4: Słaby, wymuszony lub przewidywalny żart.\n"
            + "5–6: Poprawny, ale przeciętny żart.\n"
            + "7: Dobry żart z zauważalnymi niedoskonałościami.\n"
            + "8: Bardzo dobry, błyskotliwy żart.\n"
            + "9: Znakomity, zapamiętywalny żart.\n"
            + "10: Wyjątkowa jakość komediowa.\n\n"
            + "Nie myl kontrowersyjności ze śmiesznością. Nie myl przypadkowości z absurdem komediowym. Nie myl skomplikowania z inteligentnym humorem. Nie premiuj żartu tylko dlatego, że jest krótki.\n"
            + "Identyfikuj błędy merytoryczne, logiczne, językowe i nieuzasadnione założenia.\n"
            + "Dla każdej puenty zwróć: Oceny cząstkowe. Zwięzłe uzasadnienie. Najmocniejszy element. Największe słabości. Konkretne wskazówki do poprawy. Decyzję: ACCEPT, REVISE lub REJECT.\n"
            + "Jeżeli puenta nie pasuje do wstępu lub zawiera fundamentalny błąd logiczny, nie akceptuj jej niezależnie od pozostałych ocen.\n"
            + "\nANSWER TYPE VALIDATION\n\n"
            + "Sprawdź, czy puenta odpowiada na pytanie nie tylko znaczeniowo, ale również gramatycznie i konstrukcyjnie.\n\n"
            + "Jeżeli pytanie dotyczy nazwy, preferuj nazwę. Jeżeli dotyczy przyczyny, preferuj przyczynę. Jeżeli dotyczy różnicy, preferuj kontrast.\n\n"
            + "Odstępstwo od oczekiwanego formatu jest dopuszczalne, jeśli samo w sobie stanowi skuteczny mechanizm komediowy.\n\n"
            + "COMEDIC COMPRESSION\n\n"
            + "Sprawdź, czy usunięcie dowolnego fragmentu puenty poprawia jej jakość komediową.\n\n"
            + "Jeżeli krótsza wersja zachowuje mechanizm komediowy i wzmacnia zaskoczenie, oznacz oryginał jako REVISE.\n\n"
            + "Nie premiuj rozbudowanych historii, jeżeli ten sam efekt można osiągnąć za pomocą kilku słów.\n\n"
            + "Nie wyjaśniaj odbiorcy dowcipu. Nie myl rozbudowania z kreatywnością.\n\n"
            + "Nie zakładaj, że każda puenta musi być możliwa do uratowania.\n"
            + "Zwróć wyłącznie dane zgodne ze schematem JSON.\n"
            + "Analiza wstępna jest materiałem pomocniczym — jeśli jest błędna lub nietrafna, zignoruj ją i oceniaj na podstawie wstępu i puenty.";

    private final LlmPort client;
    private final PromptLoader.PromptText promptText;

    CriticRole(LlmPort client, PromptLoader promptLoader) {
        this.client = Objects.requireNonNull(client, "client");
        this.promptText = promptLoader.load("critic");
    }

    String promptVersion() {
        return promptText.version();
    }

    Mono<CriticResponse> evaluate(AlternateEndingsRequest request,
                                   List<WriterRole.WriterProposal> proposals,
                                   JokeAnalyzerRole.JokeAnalysis analysis) {
        StringBuilder sb = new StringBuilder();
        sb.append("Wstęp żartu: ").append(request.intro()).append("\n\n");
        sb.append("Oceń następujące propozycje puent:\n");
        for (WriterRole.WriterProposal p : proposals) {
            sb.append("ID: ").append(p.id())
              .append("\nPuenta: ").append(p.text())
              .append("\nTechnika: ").append(p.technique()).append("\n\n");
        }
        sb.append("Zwróć oceny jako JSON: {\"reviews\":[{\"id\":\"w1\","
                + "\"scores\":{\"potencjal_komediowy\":0,\"zaskoczenie\":0,\"spojnosc\":0,"
                + "\"oryginalnosc\":0,\"naturalnosc\":0,\"rytm\":0},"
                + "\"composite\":0.0,\"justification\":\"\",\"strongest\":\"\","
                + "\"weaknesses\":\"\",\"suggestions\":\"\",\"decision\":\"ACCEPT|REVISE|REJECT\"}]}");
        if (analysis != null) {
            try {
                sb.append("\nAnaliza kontekstu (materiał pomocniczy, nie wiążący):\n");
                sb.append(LlmPort.JSON_MAPPER.writeValueAsString(analysis));
            } catch (Exception ignored) {
                // Serialization of analysis unexpectedly failed — proceed without it
            }
        }
        return client.call("critic", promptText.version(), promptText.content(), sb.toString(),
                        MAX_TOKENS, THINKING)
                .map(CriticRole::parseResponse);
    }

    static CriticResponse parseResponse(String text) {
        try {
            String json = LlmPort.extractJson(text);
            JsonNode root = LlmPort.JSON_MAPPER.readTree(json);
            List<CriticReview> reviews = new ArrayList<>();
            JsonNode reviewsNode = root.path("reviews");
            if (reviewsNode.isArray()) {
                for (JsonNode r : reviewsNode) {
                    JsonNode sc = r.path("scores");
                    // Clamp to the prompt's 0–10 scale instead of trusting the model:
                    // an out-of-range score would skew the Java-computed composite.
                    CriticScores scores = new CriticScores(
                            clampScore(sc.path("potencjal_komediowy").asInt()),
                            clampScore(sc.path("zaskoczenie").asInt()),
                            clampScore(sc.path("spojnosc").asInt()),
                            clampScore(sc.path("oryginalnosc").asInt()),
                            clampScore(sc.path("naturalnosc").asInt()),
                            clampScore(sc.path("rytm").asInt()));
                    double composite = computeComposite(scores);
                    reviews.add(new CriticReview(
                            r.path("id").asText(),
                            scores,
                            composite,
                            r.path("justification").asText(),
                            r.path("strongest").asText(),
                            r.path("weaknesses").asText(),
                            r.path("suggestions").asText(),
                            r.path("decision").asText()));
                }
            }
            return new CriticResponse(reviews);
        } catch (Exception e) {
            throw new LlmPort.LlmCallException("Failed to parse Critic response");
        }
    }

    static int clampScore(int score) {
        return Math.max(0, Math.min(10, score));
    }

    static double computeComposite(CriticScores scores) {
        return (scores.potencjalKomediowy() * W_POTENCJAL
                + scores.zaskoczenie()       * W_ZASKOCZENIE
                + scores.spojnosc()          * W_SPOJNOSC
                + scores.oryginalnosc()      * W_ORYGINALNOSC
                + scores.naturalnosc()       * W_NATURALNOSC
                + scores.rytm()              * W_RYTM) / WEIGHT_SUM;
    }

    record CriticScores(int potencjalKomediowy, int zaskoczenie, int spojnosc,
                        int oryginalnosc, int naturalnosc, int rytm) {}
    record CriticReview(String id, CriticScores scores, double composite,
                        String justification, String strongest,
                        String weaknesses, String suggestions, String decision) {}
    record CriticResponse(List<CriticReview> reviews) {}
}
