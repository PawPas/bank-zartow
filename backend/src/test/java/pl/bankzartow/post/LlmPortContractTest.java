package pl.bankzartow.post;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Port contract test: verifies that all four roles work with any LlmPort implementation,
 * not just with LlmClient.
 */
class LlmPortContractTest {

    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Długa droga", "No i co z tego?");

    static LlmPort fakeThatReturns(String responseJson) {
        return new LlmPort() {
            @Override
            public Mono<String> call(String role, String promptVersion,
                                     String systemPrompt, String userMessage,
                                     int maxTokens, LlmClient.ThinkingConfig thinking) {
                return Mono.just(responseJson);
            }
            @Override
            public String modelName() { return "fake-model"; }
            @Override
            public String provider() { return "fake-provider"; }
        };
    }

    @Test
    void writerRoleWorksWithFakePort() {
        LlmPort fake = fakeThatReturns(
                "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta\",\"technique\":\"irony\",\"selfScore\":8}"
                + "]}");

        WriterRole role = new WriterRole(fake, new PromptLoader());
        WriterRole.WriterResponse response = role.generate(REQUEST, null).block();

        assertThat(response).isNotNull();
        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).text()).isEqualTo("Puenta");
    }

    @Test
    void criticRoleWorksWithFakePort() {
        LlmPort fake = fakeThatReturns(
                "{\"reviews\":[{\"id\":\"w1\","
                + "\"scores\":{\"potencjal_komediowy\":8,\"zaskoczenie\":7,\"spojnosc\":8,"
                + "\"oryginalnosc\":7,\"naturalnosc\":8,\"rytm\":7},"
                + "\"composite\":7.5,\"justification\":\"ok\",\"strongest\":\"s\","
                + "\"weaknesses\":\"none\",\"suggestions\":\"none\",\"decision\":\"ACCEPT\"}]}");

        CriticRole role = new CriticRole(fake, new PromptLoader());
        List<WriterRole.WriterProposal> proposals = List.of(
                new WriterRole.WriterProposal("w1", "Puenta", "irony", 8));
        CriticRole.CriticResponse response = role.evaluate(REQUEST, proposals, null).block();

        assertThat(response).isNotNull();
        assertThat(response.reviews()).hasSize(1);
        assertThat(response.reviews().get(0).decision()).isEqualTo("ACCEPT");
    }

    @Test
    void doctorRoleWorksWithFakePort() {
        LlmPort fake = fakeThatReturns(
                "{\"results\":[{\"status\":\"OK\",\"id\":\"w1\","
                + "\"versions\":[{\"variant\":\"shorter\",\"text\":\"Krótsza\"}]}]}");

        DoctorRole role = new DoctorRole(fake, new PromptLoader());
        CriticRole.CriticScores scores =
                new CriticRole.CriticScores(7, 7, 7, 7, 7, 7);
        CriticRole.CriticReview review =
                new CriticRole.CriticReview("w1", scores, 7.0, "ok", "s", "w", "s", "REVISE");
        List<DoctorRole.ReviseItem> items = List.of(
                new DoctorRole.ReviseItem("w1", "Oryginalna puenta", review));
        List<DoctorRole.DoctorResult> results = role.reviseAll(REQUEST, items, null).block();

        assertThat(results).hasSize(1);
        assertThat(results.get(0).versions()).hasSize(1);
        assertThat(results.get(0).versions().get(0).text()).isEqualTo("Krótsza");
    }

    @Test
    void jokeAnalyzerRoleWorksWithFakePort() {
        LlmPort fake = fakeThatReturns(
                "{\"jokeType\":\"QUESTION_ANSWER\",\"language\":\"pl\","
                + "\"keywords\":[\"droga\"],\"preferredMechanisms\":[\"MISDIRECTION\"],"
                + "\"semanticAssociations\":[\"podróż\"],"
                + "\"constraints\":{\"preferredMaxWords\":15,\"preserveDialogue\":false,"
                + "\"preserveSetup\":true,\"avoidForeignLanguageWordplay\":true}}");

        JokeAnalyzerRole role = new JokeAnalyzerRole(fake, new PromptLoader());
        JokeAnalyzerRole.JokeAnalysis analysis = role.analyze(REQUEST).block();

        assertThat(analysis).isNotNull();
        assertThat(analysis.jokeType()).isEqualTo("QUESTION_ANSWER");
        assertThat(analysis.language()).isEqualTo("pl");
    }

    @Test
    void fakePortModelNameAndProviderAreAccessible() {
        LlmPort fake = fakeThatReturns("{}");

        assertThat(fake.modelName()).isEqualTo("fake-model");
        assertThat(fake.provider()).isEqualTo("fake-provider");
    }
}
