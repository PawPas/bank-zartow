package pl.bankzartow.post;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.TextNormalizer;

@Component
class DeterministicCandidateFilter {

    // Priority order for rejection rules — first matching rule decides, subsequent rules skipped:
    // 1. TOO_LONG — raw character count exceeds maxLength
    // 2. DUPLICATE — normalized text already seen among accepted candidates in this run
    // 3. PREDICTABLE_ENDING — normalized text matches or is contained by a normalized blacklist entry
    static final String STAGE = "deterministic_filter";
    static final String TOO_LONG = "TOO_LONG";
    static final String DUPLICATE = "DUPLICATE";
    static final String PREDICTABLE_ENDING = "PREDICTABLE_ENDING";

    private final GenerationCandidateService candidateService;
    private final FilterProperties properties;

    DeterministicCandidateFilter(GenerationCandidateService candidateService, FilterProperties properties) {
        this.candidateService = candidateService;
        this.properties = properties;
    }

    FilterResult filter(List<CandidateInput> candidates, List<String> predictableEndings) {
        if (candidates.isEmpty()) {
            return new FilterResult(List.of());
        }

        List<String> normalizedBlacklist = predictableEndings.stream()
                .map(e -> TextNormalizer.normalize(e).toLowerCase())
                .filter(s -> !s.isEmpty())
                .toList();

        // LinkedHashSet: insertion-ordered for determinism, O(1) lookup for duplicate detection
        LinkedHashSet<String> seenNormalized = new LinkedHashSet<>();
        List<FilteredCandidate> results = new ArrayList<>();

        for (CandidateInput input : candidates) {
            String punchline = input.punchline();
            String reason = null;

            if (punchline.length() > properties.maxLength()) {
                reason = TOO_LONG;
            } else {
                String normalized = TextNormalizer.normalize(punchline);
                if (seenNormalized.contains(normalized)) {
                    reason = DUPLICATE;
                } else {
                    String normalizedLower = normalized.toLowerCase();
                    for (String entry : normalizedBlacklist) {
                        if (normalizedLower.contains(entry) || entry.contains(normalizedLower)) {
                            reason = PREDICTABLE_ENDING;
                            break;
                        }
                    }
                    if (reason == null) {
                        seenNormalized.add(normalized);
                    }
                }
            }

            GenerationCandidate saved;
            if (reason != null) {
                saved = candidateService.saveRejected(
                        input.generationId(), punchline, input.technique(),
                        input.provider(), input.model(), input.promptVersion(),
                        STAGE, reason);
            } else {
                saved = candidateService.save(
                        input.generationId(), punchline, input.technique(),
                        input.provider(), input.model(), input.promptVersion());
            }
            results.add(new FilteredCandidate(saved, reason));
        }

        return new FilterResult(List.copyOf(results));
    }
}
