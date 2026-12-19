package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import java.time.Instant;
import java.util.List;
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
        filter = new DeterministicCandidateFilter(candidateService, new FilterProperties(MAX_LENGTH, 2, 2));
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
    void acceptsCaseDifferentPunchlinesAsDistinct() {
        FilterResult result = filter.filter(
                List.of(input("Hello"), input("hello")), List.of());

        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).accepted()).isTrue();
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

    // ---- Determinism ----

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

    // ---- Rule 4: REPEATED_PREFIX ----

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

    @Test
    void sixCandidatesWithSamePrefixReducedToTwoFromDifferentAuthors() {
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 2, 2));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Powiedziałem mu że to",    "A1", "p", "m", "v"),
                new CandidateInput("g1", "Powiedziałem mu że tamto", "A1", "p", "m", "v"),
                new CandidateInput("g1", "Powiedziałem mu, że coś",  "A2", "p", "m", "v"),
                new CandidateInput("g1", "Powiedziałem mu że nic",   "A1", "p", "m", "v"),
                new CandidateInput("g1", "Powiedziałem mu że blah",  "A2", "p", "m", "v"),
                new CandidateInput("g1", "Powiedziałem mu że wiele", "A2", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        long accepted = result.candidates().stream().filter(FilteredCandidate::accepted).count();
        assertThat(accepted).isEqualTo(2);

        Set<String> survivorTechniques = result.candidates().stream()
                .filter(FilteredCandidate::accepted)
                .map(c -> c.candidate().getTechnique())
                .collect(Collectors.toSet());
        assertThat(survivorTechniques).containsExactlyInAnyOrder("A1", "A2");

        result.candidates().stream()
                .filter(c -> !c.accepted())
                .forEach(c -> assertThat(c.rejectionReason())
                        .isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX));
    }

    @Test
    void roundRobinWithThreeAuthorsPicksFirstTwoInOrder() {
        // A1, A2, A3 each appear in order; maxPerPrefix=2 → first from A1, first from A2 survive
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 2, 2));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Miał rację zawsze",    "A1", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację wcześniej", "A2", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację nigdy",     "A3", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację potem",     "A1", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację kiedyś",    "A2", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację dalej",     "A3", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        // Round 1: slot 0 → A1[0] (pos 0), slot 1 → A2[0] (pos 1) → maxPerPrefix reached
        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).accepted()).isTrue();
        assertThat(result.candidates().get(2).rejectionReason()).isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
        assertThat(result.candidates().get(3).rejectionReason()).isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
        assertThat(result.candidates().get(4).rejectionReason()).isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
        assertThat(result.candidates().get(5).rejectionReason()).isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
    }

    @Test
    void punchlinesWithFewerWordsThanPrefixWordsAreExemptFromLimit() {
        // "tak" = 1 word < prefixWords=2 → always exempt, never rejected by REPEATED_PREFIX
        // even with maxPerPrefix=1 that would reject any 2-word group with 2+ entries
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 2, 1));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "tak naprawdę coś",   "A1", "p", "m", "v"), // 3 words, subject
                new CandidateInput("g1", "tak naprawdę więcej", "A2", "p", "m", "v"), // 3 words, same prefix
                new CandidateInput("g1", "słońce",              "A1", "p", "m", "v"), // 1 word, exempt
                new CandidateInput("g1", "księżyc",             "A2", "p", "m", "v")  // 1 word, exempt
        );

        FilterResult result = f.filter(candidates, List.of());

        // "tak naprawdę" group: 2 entries, maxPerPrefix=1 → 1 survivor, 1 rejected
        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
        // 1-word punchlines are exempt
        assertThat(result.candidates().get(2).accepted()).isTrue();
        assertThat(result.candidates().get(3).accepted()).isTrue();
    }

    @Test
    void originalInputOrderIsPreservedInResults() {
        // pos 0: "Miał rację" prefix, A2 — first in group, survives
        // pos 1: different prefix — survives
        // pos 2: "Miał rację" prefix, A1 — second in group with maxPerPrefix=1 → rejected
        DeterministicCandidateFilter f = new DeterministicCandidateFilter(
                candidateService, new FilterProperties(200, 2, 1));
        List<CandidateInput> candidates = List.of(
                new CandidateInput("g1", "Miał rację zawsze",   "A2", "p", "m", "v"),
                new CandidateInput("g1", "Poszedłem do sklepu", "A1", "p", "m", "v"),
                new CandidateInput("g1", "Miał rację wcześniej", "A1", "p", "m", "v")
        );

        FilterResult result = f.filter(candidates, List.of());

        assertThat(result.candidates()).hasSize(3);
        assertThat(result.candidates().get(0).candidate().getPunchline()).isEqualTo("Miał rację zawsze");
        assertThat(result.candidates().get(0).accepted()).isTrue();
        assertThat(result.candidates().get(1).accepted()).isTrue();
        assertThat(result.candidates().get(2).candidate().getPunchline()).isEqualTo("Miał rację wcześniej");
        assertThat(result.candidates().get(2).rejectionReason())
                .isEqualTo(DeterministicCandidateFilter.REPEATED_PREFIX);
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
}
