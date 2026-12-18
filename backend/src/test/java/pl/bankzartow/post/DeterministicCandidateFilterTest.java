package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import java.time.Instant;
import java.util.List;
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
        filter = new DeterministicCandidateFilter(candidateService, new FilterProperties(MAX_LENGTH));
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
