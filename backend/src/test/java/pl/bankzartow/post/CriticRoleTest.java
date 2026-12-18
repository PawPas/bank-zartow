package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CriticRoleTest {

    // ---- SYSTEM_PROMPT: new section checks ----

    @Test
    void promptLoaderFileContentMatchesSystemPromptConstant() {
        PromptLoader.PromptText loaded = new PromptLoader().load("critic");
        assertThat(loaded.content()).isEqualTo(CriticRole.SYSTEM_PROMPT);
        assertThat(loaded.version()).isEqualTo("critic/v1");
    }

    @Test
    void systemPromptContainsAnswerTypeValidationSection() {
        assertThat(CriticRole.SYSTEM_PROMPT).contains("ANSWER TYPE VALIDATION");
    }

    @Test
    void systemPromptContainsComedicCompressionSection() {
        assertThat(CriticRole.SYSTEM_PROMPT).contains("COMEDIC COMPRESSION");
    }

    @Test
    void systemPromptContainsReviseForShorterPunchline() {
        assertThat(CriticRole.SYSTEM_PROMPT)
                .contains("Jeżeli krótsza wersja zachowuje mechanizm komediowy i wzmacnia zaskoczenie, oznacz oryginał jako REVISE");
    }

    // ---- SYSTEM_PROMPT: existing content checks ----

    @Test
    void systemPromptContainsScoringCriteria() {
        assertThat(CriticRole.SYSTEM_PROMPT).contains("Potencjał komediowy");
        assertThat(CriticRole.SYSTEM_PROMPT).contains("Element zaskoczenia");
    }

    @Test
    void systemPromptContainsDecisionValues() {
        assertThat(CriticRole.SYSTEM_PROMPT).contains("ACCEPT");
        assertThat(CriticRole.SYSTEM_PROMPT).contains("REVISE");
        assertThat(CriticRole.SYSTEM_PROMPT).contains("REJECT");
    }

    // ---- clampScore ----

    @Test
    void clampScore_zeroReturnedForNegativeInput() {
        assertThat(CriticRole.clampScore(-5)).isEqualTo(0);
    }

    @Test
    void clampScore_tenReturnedForOverTen() {
        assertThat(CriticRole.clampScore(15)).isEqualTo(10);
    }

    @Test
    void clampScore_boundaryValuesPreserved() {
        assertThat(CriticRole.clampScore(0)).isEqualTo(0);
        assertThat(CriticRole.clampScore(10)).isEqualTo(10);
        assertThat(CriticRole.clampScore(5)).isEqualTo(5);
    }

    // ---- computeComposite ----

    @Test
    void computeComposite_allTenGivesMaxScore() {
        CriticRole.CriticScores allTen = new CriticRole.CriticScores(10, 10, 10, 10, 10, 10);

        double composite = CriticRole.computeComposite(allTen);

        assertThat(composite).isEqualTo(10.0);
    }

    @Test
    void computeComposite_allZeroGivesZero() {
        CriticRole.CriticScores allZero = new CriticRole.CriticScores(0, 0, 0, 0, 0, 0);

        double composite = CriticRole.computeComposite(allZero);

        assertThat(composite).isEqualTo(0.0);
    }

    // ---- parseResponse: happy path ----

    @Test
    void parseResponse_extractsAcceptDecision() {
        String json = "{\"reviews\":[{\"id\":\"w1\","
                + "\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":7,\"spojnosc\":9,"
                + "\"oryginalnosc\":6,\"naturalnosc\":8,\"rytm\":7},"
                + "\"composite\":7.6,\"justification\":\"dobry zart\",\"strongest\":\"zaskoczenie\","
                + "\"weaknesses\":\"brak\",\"suggestions\":\"none\",\"decision\":\"ACCEPT\"}]}";

        CriticRole.CriticResponse response = CriticRole.parseResponse(json);

        assertThat(response.reviews()).hasSize(1);
        assertThat(response.reviews().get(0).id()).isEqualTo("w1");
        assertThat(response.reviews().get(0).decision()).isEqualTo("ACCEPT");
    }

    @Test
    void parseResponse_clampsOutOfRangeScores() {
        String json = "{\"reviews\":[{\"id\":\"w2\","
                + "\"scores\":{\"potencjal_komediowy\":15,\"zaskoczenie\":-2,\"spojnosc\":5,"
                + "\"oryginalnosc\":5,\"naturalnosc\":5,\"rytm\":5},"
                + "\"composite\":5.0,\"justification\":\"\",\"strongest\":\"\","
                + "\"weaknesses\":\"\",\"suggestions\":\"\",\"decision\":\"REVISE\"}]}";

        CriticRole.CriticResponse response = CriticRole.parseResponse(json);

        CriticRole.CriticScores scores = response.reviews().get(0).scores();
        assertThat(scores.potencjalKomediowy()).isEqualTo(10);
        assertThat(scores.zaskoczenie()).isEqualTo(0);
    }

    @Test
    void parseResponse_emptyReviewsListReturnsEmptyResponse() {
        String json = "{\"reviews\":[]}";

        CriticRole.CriticResponse response = CriticRole.parseResponse(json);

        assertThat(response.reviews()).isEmpty();
    }

    @Test
    void parseResponse_multipleReviewsExtractedInOrder() {
        String json = "{\"reviews\":["
                + "{\"id\":\"w1\",\"scores\":{\"potencjal_komediowy\":7,\"zaskoczenie\":7,"
                + "\"spojnosc\":7,\"oryginalnosc\":7,\"naturalnosc\":7,\"rytm\":7},"
                + "\"composite\":7.0,\"justification\":\"\",\"strongest\":\"\","
                + "\"weaknesses\":\"\",\"suggestions\":\"\",\"decision\":\"ACCEPT\"},"
                + "{\"id\":\"w2\",\"scores\":{\"potencjal_komediowy\":3,\"zaskoczenie\":3,"
                + "\"spojnosc\":3,\"oryginalnosc\":3,\"naturalnosc\":3,\"rytm\":3},"
                + "\"composite\":3.0,\"justification\":\"\",\"strongest\":\"\","
                + "\"weaknesses\":\"\",\"suggestions\":\"\",\"decision\":\"REJECT\"}"
                + "]}";

        CriticRole.CriticResponse response = CriticRole.parseResponse(json);

        assertThat(response.reviews()).hasSize(2);
        assertThat(response.reviews()).extracting(CriticRole.CriticReview::id)
                .containsExactly("w1", "w2");
    }

    @Test
    void parseResponse_throwsOnInvalidJson() {
        assertThatThrownBy(() -> CriticRole.parseResponse("not json"))
                .isInstanceOf(LlmClient.LlmCallException.class);
    }
}
