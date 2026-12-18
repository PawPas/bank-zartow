package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JokeAnalyzerRoleTest {

    private static final String FULL_VALID_JSON =
            "{\"jokeType\":\"KNOCK_KNOCK\",\"language\":\"pl\","
            + "\"keywords\":[\"kran\",\"puk\"],"
            + "\"preferredMechanisms\":[\"DOUBLE_MEANING\",\"WORDPLAY\",\"PERSONIFICATION\"],"
            + "\"semanticAssociations\":[\"zakręcony\",\"odkręcanie\",\"cieknący kran\"],"
            + "\"constraints\":{"
            + "\"preferredMaxWords\":12,"
            + "\"preserveDialogue\":true,"
            + "\"preserveSetup\":true,"
            + "\"avoidForeignLanguageWordplay\":true}}";

    // ---- parseResponse: happy path ----

    @Test
    void parseResponse_happyPath_allFieldsCorrect() {
        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(FULL_VALID_JSON);

        assertThat(result.jokeType()).isEqualTo("KNOCK_KNOCK");
        assertThat(result.language()).isEqualTo("pl");
        assertThat(result.keywords()).containsExactly("kran", "puk");
        assertThat(result.preferredMechanisms()).containsExactly(
                "DOUBLE_MEANING", "WORDPLAY", "PERSONIFICATION");
        assertThat(result.semanticAssociations()).containsExactly(
                "zakręcony", "odkręcanie", "cieknący kran");
        assertThat(result.predictableEndings()).isEmpty();
        assertThat(result.constraints().preferredMaxWords()).isEqualTo(12);
        assertThat(result.constraints().preserveDialogue()).isTrue();
        assertThat(result.constraints().preserveSetup()).isTrue();
        assertThat(result.constraints().avoidForeignLanguageWordplay()).isTrue();
    }

    @Test
    void parseResponse_happyPath_expectedAnswerTypeIsNullWhenAbsent() {
        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(FULL_VALID_JSON);

        assertThat(result.expectedAnswerType()).isNull();
    }

    // ---- parseResponse: expectedAnswerType ----

    @Test
    void parseResponse_expectedAnswerTypePresent_returnedCorrectly() {
        String json = "{\"jokeType\":\"RIDDLE\",\"language\":\"pl\","
                + "\"expectedAnswerType\":\"REASON\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":10,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.expectedAnswerType()).isEqualTo("REASON");
    }

    @Test
    void parseResponse_expectedAnswerTypeMissing_returnsNull() {
        String json = "{\"jokeType\":\"ONE_LINER\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":15,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.expectedAnswerType()).isNull();
    }

    @Test
    void parseResponse_expectedAnswerTypeEmpty_returnsNull() {
        String json = "{\"jokeType\":\"QUESTION_ANSWER\",\"language\":\"pl\","
                + "\"expectedAnswerType\":\"\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.expectedAnswerType()).isNull();
    }

    // ---- parseResponse: fail-soft truncation ----

    @Test
    void parseResponse_semanticAssociationsTruncatedToFifteen() {
        String associations = IntStream.rangeClosed(1, 20)
                .mapToObj(i -> "\"assoc" + i + "\"")
                .collect(Collectors.joining(","));
        String json = "{\"jokeType\":\"ANECDOTE\",\"language\":\"pl\","
                + "\"keywords\":[],"
                + "\"preferredMechanisms\":[],"
                + "\"semanticAssociations\":[" + associations + "],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.semanticAssociations()).hasSize(15);
        assertThat(result.semanticAssociations().get(0)).isEqualTo("assoc1");
        assertThat(result.semanticAssociations().get(14)).isEqualTo("assoc15");
    }

    @Test
    void parseResponse_preferredMechanismsTruncatedToFive() {
        String mechanisms = IntStream.rangeClosed(1, 8)
                .mapToObj(i -> "\"MECH" + i + "\"")
                .collect(Collectors.joining(","));
        String json = "{\"jokeType\":\"ONE_LINER\",\"language\":\"pl\","
                + "\"keywords\":[],"
                + "\"preferredMechanisms\":[" + mechanisms + "],"
                + "\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":15,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.preferredMechanisms()).hasSize(5);
        assertThat(result.preferredMechanisms().get(0)).isEqualTo("MECH1");
        assertThat(result.preferredMechanisms().get(4)).isEqualTo("MECH5");
    }

    // ---- parseResponse: predictableEndings ----

    @Test
    void parseResponse_predictableEndingsParsedCorrectly() {
        String json = "{\"jokeType\":\"QUESTION_ANSWER\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"predictableEndings\":[\"Bo tak\",\"Nie wiem\",\"Bo jest głupi\"],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.predictableEndings()).containsExactly("Bo tak", "Nie wiem", "Bo jest głupi");
    }

    @Test
    void parseResponse_predictableEndingsTruncatedToFive() {
        String endings = IntStream.rangeClosed(1, 8)
                .mapToObj(i -> "\"ending" + i + "\"")
                .collect(Collectors.joining(","));
        String json = "{\"jokeType\":\"ONE_LINER\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"predictableEndings\":[" + endings + "],"
                + "\"constraints\":{\"preferredMaxWords\":15,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.predictableEndings()).hasSize(5);
        assertThat(result.predictableEndings().get(0)).isEqualTo("ending1");
        assertThat(result.predictableEndings().get(4)).isEqualTo("ending5");
    }

    @Test
    void parseResponse_predictableEndingsMissingReturnsEmptyList() {
        String json = "{\"jokeType\":\"RIDDLE\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":10,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.predictableEndings()).isEmpty();
    }

    // ---- parseResponse: fail-soft defaults for constraints ----

    @Test
    void parseResponse_missingPreferredMaxWordsDefaultsTwenty() {
        String json = "{\"jokeType\":\"STORY\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preserveDialogue\":false,\"preserveSetup\":true,"
                + "\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.constraints().preferredMaxWords()).isEqualTo(20);
    }

    @Test
    void parseResponse_missingPreserveSetupDefaultsTrue() {
        String json = "{\"jokeType\":\"ONE_LINER\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":10,\"preserveDialogue\":false,"
                + "\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.constraints().preserveSetup()).isTrue();
    }

    @Test
    void parseResponse_missingPreserveDialogueDefaultsFalse() {
        String json = "{\"jokeType\":\"ANECDOTE\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveSetup\":true,"
                + "\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.constraints().preserveDialogue()).isFalse();
    }

    @Test
    void parseResponse_missingAvoidForeignLanguageWordplayDefaultsFalse() {
        String json = "{\"jokeType\":\"RIDDLE\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":10,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.constraints().avoidForeignLanguageWordplay()).isFalse();
    }

    @Test
    void parseResponse_missingConstraintsObjectUsesAllDefaults() {
        String json = "{\"jokeType\":\"OTHER\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[]}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.constraints().preferredMaxWords()).isEqualTo(20);
        assertThat(result.constraints().preserveSetup()).isTrue();
        assertThat(result.constraints().preserveDialogue()).isFalse();
        assertThat(result.constraints().avoidForeignLanguageWordplay()).isFalse();
    }

    // ---- parseResponse: edge case — UNKNOWN jokeType with empty lists ----

    @Test
    void parseResponse_unknownJokeTypeWithEmptyListsSucceeds() {
        String json = "{\"jokeType\":\"UNKNOWN\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        JokeAnalyzerRole.JokeAnalysis result = JokeAnalyzerRole.parseResponse(json);

        assertThat(result.jokeType()).isEqualTo("UNKNOWN");
        assertThat(result.keywords()).isEmpty();
        assertThat(result.preferredMechanisms()).isEmpty();
        assertThat(result.semanticAssociations()).isEmpty();
    }

    // ---- parseResponse: fail-hard — missing or empty jokeType ----

    @Test
    void parseResponse_emptyJokeTypeThrowsLlmCallException() {
        String json = "{\"jokeType\":\"\",\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        assertThatThrownBy(() -> JokeAnalyzerRole.parseResponse(json))
                .isInstanceOf(LlmClient.LlmCallException.class);
    }

    @Test
    void parseResponse_missingJokeTypeThrowsLlmCallException() {
        String json = "{\"language\":\"pl\","
                + "\"keywords\":[],\"preferredMechanisms\":[],\"semanticAssociations\":[],"
                + "\"constraints\":{\"preferredMaxWords\":20,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}";

        assertThatThrownBy(() -> JokeAnalyzerRole.parseResponse(json))
                .isInstanceOf(LlmClient.LlmCallException.class);
    }

    @Test
    void parseResponse_invalidJsonThrowsLlmCallException() {
        assertThatThrownBy(() -> JokeAnalyzerRole.parseResponse("not json"))
                .isInstanceOf(LlmClient.LlmCallException.class);
    }

    // ---- SYSTEM_PROMPT: content checks ----

    @Test
    void promptLoaderFileContentMatchesSystemPromptConstant() {
        PromptLoader.PromptText loaded = new PromptLoader().load("analyzer");
        assertThat(loaded.content()).isEqualTo(JokeAnalyzerRole.SYSTEM_PROMPT);
        assertThat(loaded.version()).isEqualTo("analyzer/v2");
    }

    @Test
    void systemPromptContainsRoleDescription() {
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("Nie generujesz gotowych puent");
    }

    @Test
    void systemPromptContainsJokeTypeList() {
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("KNOCK_KNOCK");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("UNKNOWN");
    }

    @Test
    void systemPromptContainsMechanismsList() {
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("MISDIRECTION");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("WORDPLAY");
    }

    @Test
    void systemPromptContainsJsonFormatInstruction() {
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("jokeType");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("preferredMechanisms");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("semanticAssociations");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("preferredMaxWords");
    }

    @Test
    void systemPromptContainsExpectedAnswerTypeValues() {
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("NAME_OR_LABEL");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("REASON");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("NARRATIVE_CONTINUATION");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("FREE_FORM");
        assertThat(JokeAnalyzerRole.SYSTEM_PROMPT).contains("expectedAnswerType");
    }

    @Test
    void maxTokensIs4000() {
        assertThat(JokeAnalyzerRole.MAX_TOKENS).isEqualTo(4000);
    }
}
