package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeterministicCandidateFilterTest {

    private static final int MAX_LENGTH = 20;

    @Mock
    private GenerationCandidateService candidateService;

    private DeterministicCandidateFilter filter;

    @BeforeEach
    void setUp() {
        filter = new DeterministicCandidateFilter(candidateService, new FilterProperties(MAX_LENGTH, 0.6));
        lenient().when(candidateService.save(any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> new GenerationCandidate(
                        inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                        inv.getArgument(3), inv.getArgument(4), inv.getArgument(5),
                        Instant.now()));
        lenient().when(candidateService.saveRejected(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    GenerationCandidate c = new GenerationCandidate(
                            inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                            inv.getArgument(3), inv.getArgument(4), inv.getArgument(5),
                            Instant.now());
                    c.markRejected(inv.getArgument(6), inv.getArgument(7));
                    return c;
                });
        lenient().when(candidateService.markRejected(any(), any(), any()))
                .thenAnswer(inv -> {
                    GenerationCandidate c = new GenerationCandidate(
                            "g1", "punchline", "tech", "provider", "model", "v1",
                            Instant.now());
                    c.markRejected(inv.getArgument(1), inv.getArgument(2));
                    return c;
                });
    }

    // ---- Rule 1: TOO_LONG ----

    @Test
    void rejectsPunchlineLongerThanMaxLength() {
        String tooLong = "a".repeat(MAX_LENGTH + 1);
        FilterResult result = filter.filter(List.of(input(tooLong)), List.of());

        assertThat(result.candidates()).hasSize(1);
        assertThat(result.candidates().get(0).rejectionReason()).isEqualTo(DeterministicCandidateFilter.TOO_LONG);
    }

    @Test
    void acceptsPunchlineExactlyAtMaxLength() {
        String exact = "a".repeat(MAX_LENGTH);
        FilterResult result = filter.filter(List.of(input(exact)), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    @Test
    void acceptsPunchlineBelowMaxLength() {
        String short_ = "a".repeat(MAX_LENGTH - 1);
        FilterResult result = filter.filter(List.of(input(short_)), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    // ---- Rule 2: DUPLICATE ----

    @Test
    void acceptsFirstOccurrenceRejectsDuplicateAfterNormalization() {
        FilterResult result = filter.filter(
                List.of(input("hello world"), input("hello  world")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).rejectionReason()).isEqualTo(DeterministicCandidateFilter.DUPLICATE);
    }

    @Test
    void doesNotMarkAsDuplicateWhenFirstOccurrenceWasRejectedAsTooLong() {
        String tooLong = "a".repeat(MAX_LENGTH + 1);
        FilterResult result = filter.filter(
                List.of(input(tooLong), input(tooLong)), List.of());

        assertThat(result.candidates().get(0).rejectionReason()).isEqualTo(DeterministicCandidateFilter.TOO_LONG);
        assertThat(result.candidates().get(1).rejectionReason()).isEqualTo(DeterministicCandidateFilter.TOO_LONG);
    }

    @Test
    void caseDifferentPunchlinesAreTreatedAsSemanticDuplicates() {
        // Rule 2 (DUPLICATE) does NOT fire: normalized texts differ ("Hello" vs "hello").
        // Rule 4 (THEME_DUPLICATE) fires: tokens are identical after lowercasing.
        FilterResult result = filter.filter(
                List.of(input("Hello"), input("hello")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).rejectionReason())
                .startsWith(DeterministicCandidateFilter.THEME_DUPLICATE);
    }

    @Test
    void thirdOccurrenceIsAlsoDuplicate() {
        FilterResult result = filter.filter(
                List.of(input("abc"), input("abc"), input("abc")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).rejectionReason()).isEqualTo(DeterministicCandidateFilter.DUPLICATE);
        assertThat(result.candidates().get(2).rejectionReason()).isEqualTo(DeterministicCandidateFilter.DUPLICATE);
    }

    // ---- Rule 3: PREDICTABLE_ENDING ----

    @Test
    void rejectsPunchlineMatchingBlacklistExactly() {
        FilterResult result = filter.filter(
                List.of(input("oczywista puenta")), List.of("oczywista puenta"));

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    @Test
    void rejectsPunchlineMatchingBlacklistCaseInsensitive() {
        FilterResult result = filter.filter(
                List.of(input("OCZYWISTA PUENTA")), List.of("oczywista puenta"));

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    @Test
    void rejectsPunchlineThatContainsBlacklistEntry() {
        FilterResult result = filter.filter(
                List.of(input("bo to oczywiste")), List.of("oczywiste"));

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    @Test
    void rejectsPunchlineContainedInBlacklistEntry() {
        FilterResult result = filter.filter(
                List.of(input("bo tak")), List.of("bo tak naprawde"));

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    @Test
    void acceptsPunchlineWithNoBlacklist() {
        FilterResult result = filter.filter(List.of(input("puenta")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    @Test
    void acceptsPunchlineNotMatchingAnyBlacklistEntry() {
        FilterResult result = filter.filter(
                List.of(input("oryginalna")), List.of("oczywista", "oklepana"));

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    // ---- Priority: earlier rule wins ----

    @Test
    void prioritizesTooLongOverPredictable() {
        String tooLong = "oczywiste ".repeat(3);
        assertThat(tooLong.length()).isGreaterThan(MAX_LENGTH);

        FilterResult result = filter.filter(
                List.of(input(tooLong)), List.of("oczywiste"));

        assertThat(result.candidates().get(0).rejectionReason()).isEqualTo(DeterministicCandidateFilter.TOO_LONG);
    }

    @Test
    void predictableEndingIsNotTrackedForDuplicateDetection() {
        // rejected candidates are never added to seenNormalized, so each predictable
        // occurrence is independently rejected — not marked as DUPLICATE of previous one
        FilterResult result = filter.filter(
                List.of(input("oczywiste"), input("oczywiste")), List.of("oczywiste"));

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
        assertThat(result.candidates().get(1).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.PREDICTABLE_ENDING);
    }

    // ---- Empty pool cases ----

    @Test
    void emptyInputReturnsEmptyResult() {
        FilterResult result = filter.filter(List.of(), List.of("cokolwiek"));

        assertThat(result.candidates()).isEmpty();
        assertThat(result.hasAccepted()).isFalse();
    }

    @Test
    void allRejectedResultReportsNoAccepted() {
        String tooLong = "a".repeat(MAX_LENGTH + 1);
        FilterResult result = filter.filter(
                List.of(input(tooLong), input(tooLong)), List.of());

        assertThat(result.hasAccepted()).isFalse();
    }

    @Test
    void someAcceptedResultReportsHasAccepted() {
        String tooLong = "a".repeat(MAX_LENGTH + 1);
        FilterResult result = filter.filter(
                List.of(input(tooLong), input("ok")), List.of());

        assertThat(result.hasAccepted()).isTrue();
    }

    // ---- Determinism (rules 1–3) ----

    @Test
    void sameInputProducesIdenticalOutputRepeatedly() {
        List<CandidateInput> candidates = List.of(
                input("ok"),
                input("ok"),
                input("oczywiste"),
                input("a".repeat(MAX_LENGTH + 1)));
        List<String> blacklist = List.of("oczywiste");

        List<String> reference = extractSummary(filter.filter(candidates, blacklist));
        for (int i = 0; i < 9; i++) {
            assertThat(extractSummary(filter.filter(candidates, blacklist)))
                    .as("iteration %d", i + 1)
                    .isEqualTo(reference);
        }
    }

    // ---- openingKey helper (utility method, unchanged) ----

    @Test
    void openingKeyNormalizesLowercaseAndRemovesPunctuation() {
        assertThat(DeterministicCandidateFilter.openingKey("Powiedziałem mu, że coś", 2))
                .isEqualTo("powiedziałem mu");
        assertThat(DeterministicCandidateFilter.openingKey("powiedziałem mu że coś", 2))
                .isEqualTo("powiedziałem mu");
    }

    @Test
    void openingKeyCommaAndLowercaseGiveSameKey() {
        assertThat(DeterministicCandidateFilter.openingKey("Powiedziałem mu,", 2))
                .isEqualTo(DeterministicCandidateFilter.openingKey("powiedziałem mu", 2));
    }

    @Test
    void openingKeyPreservesPolishChars() {
        assertThat(DeterministicCandidateFilter.openingKey("Żółta łódź płynie", 2))
                .isEqualTo("żółta łódź");
    }

    // ---- semanticTokens helper ----

    @Test
    void semanticTokensSkipsLeadingPolishNumeral() {
        assertThat(DeterministicCandidateFilter.semanticTokens("Dwie: jedna je a druga tłumaczy."))
                .doesNotContain("dwie")
                .contains("jedna", "je", "a", "druga");
    }

    @Test
    void semanticTokensSkipsLeadingZadnej() {
        assertThat(DeterministicCandidateFilter.semanticTokens("Żadnej. To żaba zaczyna dzień."))
                .doesNotContain("żadnej")
                .contains("to", "żaba", "zaczyna");
    }

    @Test
    void semanticTokensDoesNotSkipNonNumeral() {
        assertThat(DeterministicCandidateFilter.semanticTokens("Blondynka poszła do sklepu."))
                .containsExactly("blondynka", "poszła", "do", "sklepu");
    }

    @Test
    void semanticTokensPreservesPolishChars() {
        List<String> tokens = DeterministicCandidateFilter.semanticTokens("Żółta żaba płynie.");
        assertThat(tokens).contains("żółta", "żaba", "płynie");
    }

    // ---- cosineSimilarity helper ----

    @Test
    void cosineSimilarityOfIdenticalVectorsIsOne() {
        Map<String, Integer> v = Map.of("kot", 1, "pies", 2);
        assertThat(DeterministicCandidateFilter.cosineSimilarity(v, v))
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-10));
    }

    @Test
    void cosineSimilarityOfDisjointVectorsIsZero() {
        Map<String, Integer> a = Map.of("kot", 1);
        Map<String, Integer> b = Map.of("pies", 1);
        assertThat(DeterministicCandidateFilter.cosineSimilarity(a, b)).isEqualTo(0.0);
    }

    @Test
    void cosineSimilarityOfEmptyVectorIsZero() {
        Map<String, Integer> empty = Map.of();
        Map<String, Integer> v = Map.of("kot", 1);
        assertThat(DeterministicCandidateFilter.cosineSimilarity(empty, v)).isEqualTo(0.0);
        assertThat(DeterministicCandidateFilter.cosineSimilarity(v, empty)).isEqualTo(0.0);
    }

    // ---- Rule 4: THEME_DUPLICATE ----

    @Test
    void singlePreAcceptedEntryNeverClustersWithItself() {
        // "ok" is well within MAX_LENGTH=20; a single accepted entry has no partner to cluster with
        FilterResult result = filter.filter(
                List.of(input("ok")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    @Test
    void highlyOverlappingPunchlinesClusterTogether() {
        // These two punchlines differ only in the last word after identical prefix.
        // After removing leading numeral, they share: pocałowała, żabę, i, dostała, księcia, z → cosine ≈ 0.857
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 0.6));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia z długami.", "A", "p", "m", "v"),
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia z kompleksami.", "B", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).rejectionReason())
                .startsWith(DeterministicCandidateFilter.THEME_DUPLICATE);
    }

    @Test
    void rejectionReasonIndicatesWinnerPunchline() {
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 0.6));
        String winner = "Pocałowała żabę i dostała księcia z długami.";
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", winner, "A", "p", "m", "v"),
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia z kompleksami.", "B", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        String reason = result.candidates().get(1).rejectionReason();
        assertThat(reason).startsWith(DeterministicCandidateFilter.THEME_DUPLICATE + ": ");
        // Reason contains the beginning of the winner punchline (up to 40 chars)
        String expectedExcerpt = winner.substring(0, Math.min(40, winner.length()));
        assertThat(reason).contains(expectedExcerpt);
    }

    @Test
    void disjointPunchlinesDoNotCluster() {
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 0.6));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Blondynka wysłała maila do administratora budynku.", "A", "p", "m", "v"),
                new CandidateInput("g1", "Żaba okazała się inwestorem na giełdzie.", "B", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).accepted()).isTrue();
    }

    @Test
    void higherThresholdPreservesMoreCandidates() {
        // With threshold=0.6: punchlines sharing ≥60% tokens cluster → fewer survivors.
        // With threshold=1.0: only exact-token-identical punchlines cluster → more survivors.
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia z długami.", "A", "p", "m", "v"),
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia z kompleksami.", "B", "p", "m", "v"),
                new CandidateInput("g1", "Pocałowała żabę i dostała księcia od razu.", "C", "p", "m", "v")
        );

        DeterministicCandidateFilter lowThreshold = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 0.6));
        DeterministicCandidateFilter highThreshold = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 1.0));

        long lowAccepted = lowThreshold.filter(candidates, List.of()).candidates().stream()
                .filter(FilteredCandidate::accepted).count();
        long highAccepted = highThreshold.filter(candidates, List.of()).candidates().stream()
                .filter(FilteredCandidate::accepted).count();

        assertThat(highAccepted).isGreaterThan(lowAccepted);
    }

    @Test
    void leadingNumeralDoesNotCauseFalseThemeCluster() {
        // "Dwie: jedna je..." is about eating; "Dwie: pocałowały żabę..." is about kissing.
        // After removing the leading numeral "dwie", the semantic content is entirely different
        // → cosine ≈ 0.0, below threshold → NOT clustered.
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 0.6));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Dwie: jedna je, a druga tłumaczy dlaczego tak mało.", "A", "p", "m", "v"),
                new CandidateInput("g1", "Dwie: pocałowały żabę i obie dostały rachunki od dentysty.", "B", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        assertThat(result.candidates().get(0).accepted()).as("eating punchline accepted").isTrue();
        assertThat(result.candidates().get(1).accepted()).as("kissing punchline accepted").isTrue();
    }

    // ---- Full fixture with 38 punchlines ----

    // Fixture structure:
    // - Positions 0–7: 8 "kissing/prince" punchlines (all sharing "pocałowała żabę i dostała księcia"
    //   with cosine ≥ 0.71 to position 0) → all cluster into ONE group, only position 0 survives
    // - Positions 8–17: 10 miscellaneous "żarówka/blondynka/żaba" punchlines, each semantically distinct
    // - Positions 18–20: 3 "Dwie:" punchlines with different topics (eating, kissing, furniture)
    // - Positions 21–37: 17 more miscellaneous punchlines on different topics
    private static final List<CandidateInput> FIXTURE_38 = List.of(
            // Kissing/prince cluster (0–7)
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia z długami.",       "A", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia z kompleksami.",   "A", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia z rodziną.",       "B", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia bez marzeń.",      "B", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia bez zajęcia.",     "A", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia bez perspektyw.",  "B", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia od razu.",         "A", "p", "m", "v"),
            new CandidateInput("g1", "Pocałowała żabę i dostała księcia natychmiast.",     "B", "p", "m", "v"),
            // Miscellaneous (8–17)
            new CandidateInput("g1", "Żadnej. To żaba zaczyna dzień od zjedzenia blondynki.",              "C", "p", "m", "v"),
            new CandidateInput("g1", "Żadnej. Blondynka przeprowadziła się tam gdzie nie ma żarówek.",     "C", "p", "m", "v"),
            new CandidateInput("g1", "Żadnej. Wszystkie wyemigrowały do Niemiec po lepsze żarówki.",       "D", "p", "m", "v"),
            new CandidateInput("g1", "Żadnej. Żaba okazała się lepszą kandydatką na stanowisko.",          "D", "p", "m", "v"),
            new CandidateInput("g1", "Bo żarówka sama wie kiedy zgasnąć i wybrała dobry moment.",          "C", "p", "m", "v"),
            new CandidateInput("g1", "Wystarczy jedna blondynka i dobry kierownik do żarówki.",             "D", "p", "m", "v"),
            new CandidateInput("g1", "Mechanik przyjechał za szybko z naprawą żarówki.",                   "C", "p", "m", "v"),
            new CandidateInput("g1", "Bo drabina była za niska żeby dosięgnąć do żarówki.",                "D", "p", "m", "v"),
            new CandidateInput("g1", "Zadzwoniła po elektryk który wymienił żarówkę na nową.",             "C", "p", "m", "v"),
            new CandidateInput("g1", "Jedna trzymała drabinę a druga kręciła żarówką nad głową.",          "D", "p", "m", "v"),
            // Dwie: punchlines with different topics (18–20)
            new CandidateInput("g1", "Dwie: jedna je, a druga tłumaczy dlaczego tak mało.",                "C", "p", "m", "v"),
            new CandidateInput("g1", "Dwie: pocałowały żabę i obie dostały rachunki od dentysty.",         "D", "p", "m", "v"),
            new CandidateInput("g1", "Dwie: jedna siedzi na kanapie, druga szuka kanapy.",                 "C", "p", "m", "v"),
            // More miscellaneous (21–37)
            new CandidateInput("g1", "Blondynka zamieniła żarówkę na LED i oszczędza prąd.",               "D", "p", "m", "v"),
            new CandidateInput("g1", "To nie blondynka to AI zamieniło żarówkę samoczynnie.",              "C", "p", "m", "v"),
            new CandidateInput("g1", "Blondynka wysłała maila do administratora budynku.",                 "D", "p", "m", "v"),
            new CandidateInput("g1", "Bo blondynka pierwsza złożyła ofertę na żarówkę online.",            "C", "p", "m", "v"),
            new CandidateInput("g1", "Żarówka się nie chciała zakręcić do oprawki.",                       "D", "p", "m", "v"),
            new CandidateInput("g1", "Bo tam była tylko jedna żarówka do odkręcenia i tyle.",              "C", "p", "m", "v"),
            new CandidateInput("g1", "Blondynka zamówiła żarówkę przez internet i czeka.",                 "D", "p", "m", "v"),
            new CandidateInput("g1", "Bo książę zgubił pocałunek gdzieś po drodze do zamku.",              "C", "p", "m", "v"),
            new CandidateInput("g1", "Żaba okazała się inwestorem i nie chciała być całowana.",            "D", "p", "m", "v"),
            new CandidateInput("g1", "Bo to była żarówka energooszczędna i nie wymagała wymiany.",         "C", "p", "m", "v"),
            new CandidateInput("g1", "Bo żaba nie chciała wody i wolała mleko zamiast.",                   "D", "p", "m", "v"),
            new CandidateInput("g1", "Blondynka poszła po drabinę i już nie wróciła z magazynu.",          "C", "p", "m", "v"),
            new CandidateInput("g1", "Bo to było za wysoko i zadzwoniła po pomoc do sąsiada.",             "D", "p", "m", "v"),
            new CandidateInput("g1", "Drabina była za krótka o jedną żarówkę niestety.",                   "C", "p", "m", "v"),
            new CandidateInput("g1", "To nie żaba to było memo od szefa biura całowania.",                 "D", "p", "m", "v"),
            new CandidateInput("g1", "Księżniczka postanowiła całować żaby zawodowo dla kariery.",         "C", "p", "m", "v"),
            new CandidateInput("g1", "Wystarczyło pocałować mopa i zamienił się w narzeczonego.",          "D", "p", "m", "v")
    );

    @Test
    void fixtureHasExactly38Punchlines() {
        assertThat(FIXTURE_38).hasSize(38);
    }

    @Test
    void leadingNumeralPunchlineNotRejectedOnFixture() {
        // "Dwie: jedna je..." (position 18) is about eating — entirely different tokens
        // from the kissing cluster and other punchlines → NOT THEME_DUPLICATE.
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));

        FilterResult result = f.filter(FIXTURE_38, List.of());

        FilteredCandidate eatingDwie = result.candidates().get(18);
        assertThat(eatingDwie.candidate().getPunchline())
                .isEqualTo("Dwie: jedna je, a druga tłumaczy dlaczego tak mało.");
        assertThat(eatingDwie.accepted())
                .as("'Dwie: jedna je...' should not be THEME_DUPLICATE")
                .isTrue();
    }

    @Test
    void kissingClusterKeepsAtMostThreeOnFixture() {
        // Positions 0–7 all share ≥71% of tokens with position 0 → cluster into one group.
        // Only the first entry (position 0) survives; positions 1–7 get THEME_DUPLICATE.
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));

        FilterResult result = f.filter(FIXTURE_38, List.of());

        List<FilteredCandidate> kissingGroup = result.candidates().subList(0, 8);
        long survivors = kissingGroup.stream().filter(FilteredCandidate::accepted).count();

        assertThat(survivors).as("at most 3 from kissing cluster survive").isLessThanOrEqualTo(3);
        assertThat(survivors).as("at least 1 survivor (the cluster winner)").isGreaterThanOrEqualTo(1);

        // All non-survivors in this group must be THEME_DUPLICATE
        kissingGroup.stream()
                .filter(c -> !c.accepted())
                .forEach(c -> assertThat(c.rejectionReason())
                        .startsWith(DeterministicCandidateFilter.THEME_DUPLICATE));
    }

    @Test
    void fixtureDeterminism() {
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));

        List<String> reference = extractSummary(f.filter(FIXTURE_38, List.of()));
        for (int i = 0; i < 4; i++) {
            assertThat(extractSummary(f.filter(FIXTURE_38, List.of())))
                    .as("iteration %d should be deterministic", i + 1)
                    .isEqualTo(reference);
        }
    }

    @Test
    void thresholdAtOnePointZeroPreventsClustering() {
        // With threshold=1.0 only entries with identical tokens would cluster.
        // The kissing punchlines differ in the last word, so cosine < 1.0 → no clustering by rule 4.
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 1.0));

        FilterResult result = f.filter(FIXTURE_38.subList(0, 8), List.of());

        long accepted = result.candidates().stream().filter(FilteredCandidate::accepted).count();
        // All 8 kissing punchlines accepted (cosine < 1.0, never clusters)
        assertThat(accepted).isEqualTo(8);
    }

    // ---- Rule 5: GRAMMAR_MISMATCH (via filterExisting with intro) ----

    @Test
    void genitiveIntroRejectsAccusativeJedną() {
        // "Ile blondynek potrzeba do..." → genitive required; "Jedną" is accusative → GRAMMAR_MISMATCH
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));
        List<GenerationCandidate> candidates = List.of(
                existingCandidate("Jedną, bo trzyma drabinę."),
                existingCandidate("Jednej, bo tak jest lepiej.")
        );

        FilterResult result = f.filterExisting(candidates, List.of(),
                "Ile blondynek potrzeba do zmiany żarówki?");

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
        assertThat(result.candidates().get(1).accepted()).isTrue();
    }

    @Test
    void genitiveIntroRejectsNominativeJedna() {
        // "Ile blondynek potrzeba do..." → genitive required; "Jedna" is in accusative list → GRAMMAR_MISMATCH
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));
        List<GenerationCandidate> candidates = List.of(existingCandidate("Jedna, bo żarówka."));

        FilterResult result = f.filterExisting(candidates, List.of(),
                "Ile blondynek potrzeba do zmiany żarówki?");

        assertThat(result.candidates().get(0).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.GRAMMAR_MISMATCH);
    }

    @Test
    void accusativeIntroAcceptsJedną() {
        // "Ile blondynek widzisz?" → accusative required; "Jedną" is accusative → accepted
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));
        List<GenerationCandidate> candidates = List.of(existingCandidate("Jedną, bo ta moja gdzieś jest."));

        FilterResult result = f.filterExisting(candidates, List.of(), "Ile blondynek widzisz?");

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    @Test
    void noIntroDoesNotBlockNumeral() {
        // null intro → classic-mode behaviour: grammar check skipped
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(1000, 0.6));
        List<GenerationCandidate> candidates = List.of(existingCandidate("Jedną, bo tak."));

        FilterResult result = f.filterExisting(candidates, List.of(), null);

        assertThat(result.candidates().get(0).accepted()).isTrue();
    }

    // ---- helpers ----

    private static CandidateInput input(String punchline) {
        return new CandidateInput("gen-1", punchline, "irony", "mock", "model-1", "v1");
    }

    private static List<String> extractSummary(FilterResult result) {
        return result.candidates().stream()
                .map(c -> c.candidate().getPunchline() + ":" + c.rejectionReason())
                .toList();
    }

    private static GenerationCandidate existingCandidate(String punchline) {
        return new GenerationCandidate("g1", punchline, "irony", "mock", "model-1", "v1", Instant.now());
    }
}
