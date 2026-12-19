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
                composite, new AlternateEnding("text-" + mechanism + "-" + composite), mechanism);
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
}
