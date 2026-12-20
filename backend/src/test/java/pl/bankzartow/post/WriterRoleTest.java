package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WriterRoleTest {

    // ---- parseResponse: selfScore parsing ----

    @Test
    void parseResponse_extractsSelfScore() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta\",\"technique\":\"irony\",\"selfScore\":9}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).selfScore()).isEqualTo(9);
    }

    @Test
    void parseResponse_keepsAllValidProposalsRegardlessOfSelfScore() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Dobra\",\"technique\":\"irony\",\"selfScore\":7},"
                + "{\"id\":\"w2\",\"text\":\"Przecietna\",\"technique\":\"absurd\",\"selfScore\":6},"
                + "{\"id\":\"w3\",\"text\":\"Zla\",\"technique\":\"misdirection\",\"selfScore\":3},"
                + "{\"id\":\"w4\",\"text\":\"Swietna\",\"technique\":\"sarcasm\",\"selfScore\":10}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        // No quality threshold any more (T-053): Writer already self-selects its best ideas
        // (T-036 prompt); a Java-side cutoff on top silently discarded proposals the model
        // had already judged good enough to pick. All 4 distinct-technique proposals survive.
        assertThat(response.proposals()).hasSize(4);
        assertThat(response.proposals()).extracting(WriterRole.WriterProposal::id)
                .containsExactly("w1", "w2", "w3", "w4");
    }

    @Test
    void parseResponse_treatsAbsentSelfScoreAsZeroAndRejects() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Bez oceny\",\"technique\":\"irony\"},"
                + "{\"id\":\"w2\",\"text\":\"Z ocena\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).id()).isEqualTo("w2");
    }

    @Test
    void parseResponse_includesProposalWithScore7() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Na granicy\",\"technique\":\"wordplay\",\"selfScore\":7}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
    }

    @Test
    void parseResponse_includesProposalWithScore6() {
        // T-053: selfScore 6 is no longer a rejection threshold — Writer already
        // self-selected this as one of its best ideas; only the 1-10 range is sanity-checked.
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Ponizej dawnej granicy\",\"technique\":\"wordplay\",\"selfScore\":6}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
    }

    @Test
    void parseResponse_rejectsSelfScoreOutOfDeclaredRange() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Zero\",\"technique\":\"wordplay\",\"selfScore\":0},"
                + "{\"id\":\"w2\",\"text\":\"Jedenascie\",\"technique\":\"absurd\",\"selfScore\":11}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).isEmpty();
    }

    // ---- parseResponse: technique deduplication ----

    @Test
    void parseResponse_removesdDuplicateTechniqueKeepingHigherScore() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Slabsza ironia\",\"technique\":\"irony\",\"selfScore\":7},"
                + "{\"id\":\"w2\",\"text\":\"Lepsza ironia\",\"technique\":\"irony\",\"selfScore\":9},"
                + "{\"id\":\"w3\",\"text\":\"Misdirection\",\"technique\":\"misdirection\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(2);
        assertThat(response.proposals()).extracting(WriterRole.WriterProposal::id)
                .containsExactly("w2", "w3");
    }

    @Test
    void parseResponse_onTieKeepsFirstProposalForDuplicateTechnique() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Pierwsza ironia\",\"technique\":\"irony\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Druga ironia\",\"technique\":\"irony\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).id()).isEqualTo("w1");
    }

    @Test
    void parseResponse_techniqueComparisonIsCaseInsensitive() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Mala ironia\",\"technique\":\"irony\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Duza ironia\",\"technique\":\"Irony\",\"selfScore\":9}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).id()).isEqualTo("w2");
    }

    @Test
    void parseResponse_techniqueComparisonTrimsWhitespace() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Ironia ze spacjami\",\"technique\":\" irony \",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Ironia czysta\",\"technique\":\"irony\",\"selfScore\":9}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseResponse(json);

        assertThat(response.proposals()).hasSize(1);
        assertThat(response.proposals().get(0).id()).isEqualTo("w2");
    }

    // ---- deduplicateByTechnique: direct unit tests ----

    @Test
    void deduplicateByTechnique_emptyListReturnsEmpty() {
        List<WriterRole.WriterProposal> result =
                WriterRole.deduplicateByTechnique(List.of());

        assertThat(result).isEmpty();
    }

    @Test
    void deduplicateByTechnique_allUniqueRetainsAll() {
        List<WriterRole.WriterProposal> input = List.of(
                new WriterRole.WriterProposal("w1", "Tekst A", "irony", 8),
                new WriterRole.WriterProposal("w2", "Tekst B", "absurd", 7),
                new WriterRole.WriterProposal("w3", "Tekst C", "misdirection", 9)
        );

        List<WriterRole.WriterProposal> result = WriterRole.deduplicateByTechnique(input);

        assertThat(result).hasSize(3);
        assertThat(result).extracting(WriterRole.WriterProposal::id)
                .containsExactly("w1", "w2", "w3");
    }

    @Test
    void deduplicateByTechnique_keepsBestScoreAcrossMultipleDuplicates() {
        List<WriterRole.WriterProposal> input = List.of(
                new WriterRole.WriterProposal("w1", "Ironia 7", "irony", 7),
                new WriterRole.WriterProposal("w2", "Ironia 10", "irony", 10),
                new WriterRole.WriterProposal("w3", "Ironia 8", "irony", 8)
        );

        List<WriterRole.WriterProposal> result = WriterRole.deduplicateByTechnique(input);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("w2");
        assertThat(result.get(0).selfScore()).isEqualTo(10);
    }

    // ---- SYSTEM_PROMPT: content checks ----

    @Test
    void promptLoaderFileContentMatchesSystemPromptConstant() {
        // T-055: the constant stays as the readable source for content-assertion tests above,
        // but the runtime value actually sent to the LLM comes from PromptLoader reading
        // prompts/writer/v2.txt. This locks the two together so they cannot silently drift.
        PromptLoader.PromptText loaded = new PromptLoader().load("writer");
        assertThat(loaded.content()).isEqualTo(WriterRole.SYSTEM_PROMPT);
        assertThat(loaded.version()).isEqualTo("writer/v3");
    }

    @Test
    void systemPromptLimitsToThreeBestProposals() {
        assertThat(WriterRole.SYSTEM_PROMPT).contains("maksymalnie trzy");
    }

    @Test
    void systemPromptRequiresSelfScoreField() {
        assertThat(WriterRole.SYSTEM_PROMPT).contains("selfScore");
    }

    @Test
    void systemPromptDoesNotForceProposalCount() {
        assertThat(WriterRole.SYSTEM_PROMPT).contains("Nie wymuszaj liczby propozycji");
    }

    // ---- parseResponse: invalid JSON ----

    @Test
    void parseResponse_throwsOnInvalidJson() {
        assertThatThrownBy(() -> WriterRole.parseResponse("not json"))
                .isInstanceOf(LlmPort.LlmCallException.class);
    }

    // ---- buildParametrizedUserMessage: mechanism and blacklist go to user message ----

    @Test
    void buildParametrizedUserMessage_includesMechanismInUserMessage() {
        AlternateEndingsRequest request = new AlternateEndingsRequest("Wstęp", "oryginalna puenta");
        WriterRole.WriterParams params = new WriterRole.WriterParams(
                WriterRole.ComedyMechanism.ANTYKLIMAKS, 5, List.of());

        String userMessage = WriterRole.buildParametrizedUserMessage(request, params, null);

        assertThat(userMessage).contains("antyklimaks");
        assertThat(WriterRole.SYSTEM_PROMPT).doesNotContain("antyklimaks");
    }

    @Test
    void buildParametrizedUserMessage_includesPredictableEndingsInUserMessage() {
        AlternateEndingsRequest request = new AlternateEndingsRequest("Wstęp", "oryginalna puenta");
        WriterRole.WriterParams params = new WriterRole.WriterParams(
                WriterRole.ComedyMechanism.GRA_SLOW, 3,
                List.of("oczywista puenta pierwsza", "oczywista puenta druga"));

        String userMessage = WriterRole.buildParametrizedUserMessage(request, params, null);

        assertThat(userMessage).contains("oczywista puenta pierwsza");
        assertThat(userMessage).contains("oczywista puenta druga");
        assertThat(WriterRole.SYSTEM_PROMPT).doesNotContain("oczywista puenta pierwsza");
    }

    @Test
    void buildParametrizedUserMessage_includesRequestedCount() {
        AlternateEndingsRequest request = new AlternateEndingsRequest("Wstęp", "oryginalna puenta");
        WriterRole.WriterParams params = new WriterRole.WriterParams(
                WriterRole.ComedyMechanism.ODWROCENIE, 7, List.of());

        String userMessage = WriterRole.buildParametrizedUserMessage(request, params, null);

        assertThat(userMessage).contains("7");
    }

    // ---- parseParametrizedResponse: count limit ----

    @Test
    void parseParametrizedResponse_limitsProposalsToRequestedCount() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta 1\",\"technique\":\"antyklimaks\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Puenta 2\",\"technique\":\"antyklimaks\",\"selfScore\":7},"
                + "{\"id\":\"w3\",\"text\":\"Puenta 3\",\"technique\":\"antyklimaks\",\"selfScore\":9},"
                + "{\"id\":\"w4\",\"text\":\"Puenta 4\",\"technique\":\"antyklimaks\",\"selfScore\":6},"
                + "{\"id\":\"w5\",\"text\":\"Puenta 5\",\"technique\":\"antyklimaks\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseParametrizedResponse(json, 3);

        assertThat(response.proposals()).hasSize(3);
    }

    // ---- parseParametrizedResponse: dedup by text, not technique ----

    @Test
    void parseParametrizedResponse_keepsEightDistinctTextsWithSameTechnique() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Tekst 1\",\"technique\":\"absurd\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Tekst 2\",\"technique\":\"absurd\",\"selfScore\":7},"
                + "{\"id\":\"w3\",\"text\":\"Tekst 3\",\"technique\":\"absurd\",\"selfScore\":9},"
                + "{\"id\":\"w4\",\"text\":\"Tekst 4\",\"technique\":\"absurd\",\"selfScore\":6},"
                + "{\"id\":\"w5\",\"text\":\"Tekst 5\",\"technique\":\"absurd\",\"selfScore\":8},"
                + "{\"id\":\"w6\",\"text\":\"Tekst 6\",\"technique\":\"absurd\",\"selfScore\":7},"
                + "{\"id\":\"w7\",\"text\":\"Tekst 7\",\"technique\":\"absurd\",\"selfScore\":9},"
                + "{\"id\":\"w8\",\"text\":\"Tekst 8\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseParametrizedResponse(json, 8);

        assertThat(response.proposals()).hasSize(8);
    }

    @Test
    void parseParametrizedResponse_deduplicatesByText() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Duplikat\",\"technique\":\"absurd\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Unikalna puenta\",\"technique\":\"absurd\",\"selfScore\":7},"
                + "{\"id\":\"w3\",\"text\":\"Duplikat\",\"technique\":\"absurd\",\"selfScore\":9}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseParametrizedResponse(json, 10);

        assertThat(response.proposals()).hasSize(2);
        assertThat(response.proposals()).extracting(WriterRole.WriterProposal::text)
                .containsExactly("Duplikat", "Unikalna puenta");
    }

    // ---- parseParametrizedResponse: server-side UUID assignment ----

    @Test
    void parseParametrizedResponse_assignsServerSideUUIDs() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Puenta\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse response = WriterRole.parseParametrizedResponse(json, 1);

        String id = response.proposals().get(0).id();
        assertThat(id).isNotEqualTo("w1");
        assertThatCode(() -> UUID.fromString(id)).doesNotThrowAnyException();
    }

    @Test
    void twoAuthors_sameLocalIds_produceUniqueServerIds() {
        String json = "{\"status\":\"OK\",\"proposals\":["
                + "{\"id\":\"w1\",\"text\":\"Tekst 1\",\"technique\":\"absurd\",\"selfScore\":8},"
                + "{\"id\":\"w2\",\"text\":\"Tekst 2\",\"technique\":\"absurd\",\"selfScore\":7},"
                + "{\"id\":\"w3\",\"text\":\"Tekst 3\",\"technique\":\"absurd\",\"selfScore\":9},"
                + "{\"id\":\"w4\",\"text\":\"Tekst 4\",\"technique\":\"absurd\",\"selfScore\":6},"
                + "{\"id\":\"w5\",\"text\":\"Tekst 5\",\"technique\":\"absurd\",\"selfScore\":8},"
                + "{\"id\":\"w6\",\"text\":\"Tekst 6\",\"technique\":\"absurd\",\"selfScore\":7},"
                + "{\"id\":\"w7\",\"text\":\"Tekst 7\",\"technique\":\"absurd\",\"selfScore\":9},"
                + "{\"id\":\"w8\",\"text\":\"Tekst 8\",\"technique\":\"absurd\",\"selfScore\":8}"
                + "]}";

        WriterRole.WriterResponse r1 = WriterRole.parseParametrizedResponse(json, 8);
        WriterRole.WriterResponse r2 = WriterRole.parseParametrizedResponse(json, 8);

        List<String> allIds = Stream.concat(r1.proposals().stream(), r2.proposals().stream())
                .map(WriterRole.WriterProposal::id)
                .toList();

        assertThat(allIds).hasSize(16);
        assertThat(new HashSet<>(allIds)).hasSize(16);
        assertThat(allIds).doesNotContain("w1", "w2", "w3", "w4", "w5", "w6", "w7", "w8");
    }

    // ---- deduplicateByText: direct unit tests ----

    @Test
    void deduplicateByText_emptyListReturnsEmpty() {
        assertThat(WriterRole.deduplicateByText(List.of())).isEmpty();
    }

    @Test
    void deduplicateByText_allDistinctTextsRetainsAll() {
        List<WriterRole.WriterProposal> input = List.of(
                new WriterRole.WriterProposal("w1", "Tekst A", "absurd", 8),
                new WriterRole.WriterProposal("w2", "Tekst B", "absurd", 7),
                new WriterRole.WriterProposal("w3", "Tekst C", "absurd", 9)
        );

        assertThat(WriterRole.deduplicateByText(input)).hasSize(3);
    }

    @Test
    void deduplicateByText_keepsSameTechniqueWithDifferentTexts() {
        List<WriterRole.WriterProposal> input = List.of(
                new WriterRole.WriterProposal("w1", "Tekst A", "absurd", 8),
                new WriterRole.WriterProposal("w2", "Tekst B", "absurd", 7),
                new WriterRole.WriterProposal("w3", "Tekst C", "absurd", 9),
                new WriterRole.WriterProposal("w4", "Tekst D", "absurd", 6),
                new WriterRole.WriterProposal("w5", "Tekst E", "absurd", 8),
                new WriterRole.WriterProposal("w6", "Tekst F", "absurd", 7),
                new WriterRole.WriterProposal("w7", "Tekst G", "absurd", 9),
                new WriterRole.WriterProposal("w8", "Tekst H", "absurd", 8)
        );

        assertThat(WriterRole.deduplicateByText(input)).hasSize(8);
    }

    @Test
    void deduplicateByText_removesIdenticalTextsKeepingFirst() {
        List<WriterRole.WriterProposal> input = List.of(
                new WriterRole.WriterProposal("w1", "Powtórzony tekst", "absurd", 8),
                new WriterRole.WriterProposal("w2", "Inny tekst", "absurd", 7),
                new WriterRole.WriterProposal("w3", "Powtórzony tekst", "absurd", 9)
        );

        List<WriterRole.WriterProposal> result = WriterRole.deduplicateByText(input);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo("w1");
        assertThat(result.get(1).id()).isEqualTo("w2");
    }
}
