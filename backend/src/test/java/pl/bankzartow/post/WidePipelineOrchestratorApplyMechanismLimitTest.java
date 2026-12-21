package pl.bankzartow.post;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link WidePipelineOrchestrator#applyMechanismLimit}.
 * No LLM calls or Spring context required.
 */
class WidePipelineOrchestratorApplyMechanismLimitTest {

    private static WidePipelineOrchestrator.ScoredCandidate sc(double composite, String mechanism) {
        return new WidePipelineOrchestrator.ScoredCandidate(
                composite, new AlternateEnding("text-" + mechanism + "-" + composite), mechanism, 0);
    }

    // ---- limit works: ≥5 mechanisms, maxCount=5, maxPerMechanism=1 → 5 different mechanisms ----

    @Test
    void limitWorks_fiveMechanisms_selectsOnePerMechanism() {
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                sc(9.0, "A"), sc(8.5, "B"), sc(8.0, "A"), sc(7.5, "C"),
                sc(7.0, "D"), sc(6.5, "E"), sc(6.0, "A"), sc(5.5, "B"));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5);

        assertThat(result.selected()).hasSize(5);
        List<String> mechanisms = result.selected().stream()
                .map(WidePipelineOrchestrator.ScoredCandidate::mechanism)
                .collect(Collectors.toList());
        // Each of A, B, C, D, E should appear exactly once
        assertThat(mechanisms).containsExactlyInAnyOrder("A", "B", "C", "D", "E");
        assertThat(result.relaxedCount()).isEqualTo(0);
    }

    // ---- relaxed limit: 2 mechanisms, maxCount=5 → still 5 results ----

    @Test
    void relaxedLimit_twoMechanisms_fillsToMaxCount() {
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                sc(9.0, "A"), sc(8.0, "B"), sc(7.0, "A"), sc(6.0, "B"), sc(5.0, "A"));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5);

        assertThat(result.selected()).hasSize(5);
        // 2 selected in pass 1 (best A and best B), 3 more from relaxed
        assertThat(result.relaxedCount()).isEqualTo(3);
    }

    // ---- pool smaller than maxCount: returns all without error ----

    @Test
    void poolSmallerThanMaxCount_returnsAll() {
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                sc(9.0, "A"), sc(8.0, "B"), sc(7.0, "C"));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5);

        assertThat(result.selected()).hasSize(3);
        assertThat(result.relaxedCount()).isEqualTo(0);
    }

    // ---- empty pool: returns empty without error ----

    @Test
    void emptyPool_returnsEmpty() {
        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(List.of(), 1, 5);

        assertThat(result.selected()).isEmpty();
        assertThat(result.relaxedCount()).isEqualTo(0);
    }

    // ---- final order: descending by composite across both passes ----

    @Test
    void finalOrder_descendingByComposite() {
        // A: best score 10.0, then 4.0; B: 7.0; C: 6.0; D: 5.0
        // maxPerMechanism=1, maxCount=5 → pass1 picks 10(A),7(B),6(C),5(D); relaxed picks 4(A)
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                sc(10.0, "A"), sc(7.0, "B"), sc(6.0, "C"), sc(5.0, "D"), sc(4.0, "A"));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5);

        assertThat(result.selected()).hasSize(5);
        List<Double> composites = result.selected().stream()
                .map(WidePipelineOrchestrator.ScoredCandidate::composite)
                .collect(Collectors.toList());
        assertThat(composites).containsExactly(10.0, 7.0, 6.0, 5.0, 4.0);
    }

    // ---- maxPerMechanism=2: accepts two from same mechanism before switching ----

    @Test
    void maxPerMechanismTwo_acceptsTwoPerMechanism() {
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                sc(9.0, "A"), sc(8.0, "A"), sc(7.0, "B"), sc(6.0, "B"), sc(5.0, "A"));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 2, 4);

        assertThat(result.selected()).hasSize(4);
        // Two A and two B selected in pass 1, no relaxed needed
        assertThat(result.relaxedCount()).isEqualTo(0);
        List<String> mechanisms = result.selected().stream()
                .map(WidePipelineOrchestrator.ScoredCandidate::mechanism)
                .collect(Collectors.toList());
        assertThat(mechanisms.stream().filter("A"::equals).count()).isEqualTo(2);
        assertThat(mechanisms.stream().filter("B"::equals).count()).isEqualTo(2);
    }

    // ---- first-word limit (4-argument overload) ----

    private static WidePipelineOrchestrator.ScoredCandidate scText(double composite,
                                                                    String mechanism,
                                                                    String text) {
        return new WidePipelineOrchestrator.ScoredCandidate(
                composite, new AlternateEnding(text), mechanism, 0);
    }

    @Test
    void firstWordLimit_caps_at_maxPerFirstWord() {
        // Three punchlines starting with "Żadnej" — only 2 should survive in top 5.
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                scText(9.0, "A", "Żadnej. Blondynka poszła do sklepu."),
                scText(8.0, "B", "Żadnej. Blondynka kupiła żarówkę."),
                scText(7.0, "C", "Żadnej. Blondynka zadzwoniła po elektryka."),
                scText(6.0, "D", "Dwie: jedna trzymała drabinę."),
                scText(5.0, "E", "Trzy: żaby skakały razem."));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5, 2);

        assertThat(result.selected()).hasSize(4); // only 2 "Żadnej" allowed, 3rd is dropped
        long zadnejCount = result.selected().stream()
                .filter(c -> c.ending().text().startsWith("Żadnej"))
                .count();
        assertThat(zadnejCount).isEqualTo(2);
    }

    @Test
    void firstWordLimitEnforcedInRelaxedPass() {
        // Pass 1: maxPerMechanism=1 → picks best from each mechanism.
        // Relaxed pass: would add more from skip list, but first-word limit still applies.
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                scText(9.0, "A", "Żadnej. Blondynka poszła."),
                scText(8.0, "A", "Żadnej. Blondynka wróciła."),
                scText(7.0, "A", "Żadnej. Blondynka zadzwoniła."),
                scText(6.0, "B", "Dwie poszły razem na spacer."));

        // maxPerMechanism=1, maxCount=4, maxPerFirstWord=2
        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 4, 2);

        // Pass 1: picks score=9 (A, "Żadnej") and score=6 (B, "Dwie") → 2 picked
        // Relaxed: score=8 (A, "Żadnej") allowed (firstWordUsed["żadnej"]=1 < 2) → adds it
        // Relaxed: score=7 (A, "Żadnej") blocked (firstWordUsed["żadnej"]=2 = 2) → skipped
        long zadnejCount = result.selected().stream()
                .filter(c -> c.ending().text().startsWith("Żadnej"))
                .count();
        assertThat(zadnejCount).isLessThanOrEqualTo(2);
    }

    @Test
    void firstWordLimitDoesNotAffectCandidatesWithDifferentFirstWords() {
        // All punchlines have different first words → first-word limit never triggers.
        List<WidePipelineOrchestrator.ScoredCandidate> candidates = List.of(
                scText(9.0, "A", "Blondynka poszła do sklepu."),
                scText(8.0, "A", "Żaba skoczyła do wody."),
                scText(7.0, "A", "Księżniczka pocałowała żabę."),
                scText(6.0, "A", "Dwie poszły razem."),
                scText(5.0, "A", "Trzy wróciły wieczorem."));

        WidePipelineOrchestrator.FinalSelection result =
                WidePipelineOrchestrator.applyMechanismLimit(candidates, 1, 5, 2);

        // maxPerMechanism=1 limits to 1 from "A" in pass 1, but relaxed fills to 5
        assertThat(result.selected()).hasSize(5);
        // No first-word limit violations
        result.selected().stream()
                .collect(Collectors.groupingBy(c ->
                        DeterministicCandidateFilter.openingKey(c.ending().text(), 1)))
                .forEach((fw, group) ->
                        assertThat(group).as("first word '%s' count", fw).hasSizeLessThanOrEqualTo(2));
    }
}
