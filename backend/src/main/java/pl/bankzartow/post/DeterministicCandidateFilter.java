package pl.bankzartow.post;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.TextNormalizer;

@Component
class DeterministicCandidateFilter {

    // Priority order for rejection rules — first matching rule decides, subsequent rules skipped:
    // 1. TOO_LONG — raw character count exceeds maxLength
    // 2. DUPLICATE — normalized text already seen among accepted candidates in this run
    // 3. PREDICTABLE_ENDING — normalized text matches or is contained by a normalized blacklist entry
    // 4. REPEATED_PREFIX — too many accepted candidates share the same opening key (round-robin selects survivors)
    static final String STAGE = "deterministic_filter";
    static final String TOO_LONG = "TOO_LONG";
    static final String DUPLICATE = "DUPLICATE";
    static final String PREDICTABLE_ENDING = "PREDICTABLE_ENDING";
    static final String REPEATED_PREFIX = "REPEATED_PREFIX";

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}\\s]+");

    private final GenerationCandidateService candidateService;
    private final FilterProperties properties;

    DeterministicCandidateFilter(GenerationCandidateService candidateService, FilterProperties properties) {
        this.candidateService = candidateService;
        this.properties = properties;
    }

    private record CandidateEntry(int index, String punchline, String technique) {}

    /**
     * Returns the first prefixWords words of the punchline after normalization,
     * lowercasing, and punctuation removal. Polish characters are preserved.
     */
    static String openingKey(String punchline, int prefixWords) {
        String normalized = TextNormalizer.normalize(punchline).toLowerCase();
        String stripped = NON_WORD.matcher(normalized).replaceAll(" ").strip();
        String[] words = stripped.isEmpty() ? new String[0] : stripped.split("\\s+");
        int take = Math.min(words.length, prefixWords);
        return String.join(" ", Arrays.copyOfRange(words, 0, take));
    }

    /**
     * Applies all four filter rules to entries and returns a parallel array of rejection reasons
     * (null means accepted). Rules 1–3 run sequentially per entry; rule 4 runs as a post-pass
     * over the pre-accepted entries.
     */
    private String[] applyAllRules(List<CandidateEntry> entries, List<String> normalizedBlacklist) {
        String[] reasons = new String[entries.size()];

        // Rules 1–3: sequential per entry
        LinkedHashSet<String> seenNormalized = new LinkedHashSet<>();
        for (CandidateEntry entry : entries) {
            String punchline = entry.punchline();
            String reason = null;

            if (punchline.length() > properties.maxLength()) {
                reason = TOO_LONG;
            } else {
                String normalized = TextNormalizer.normalize(punchline);
                if (seenNormalized.contains(normalized)) {
                    reason = DUPLICATE;
                } else {
                    String normalizedLower = normalized.toLowerCase();
                    for (String blacklistEntry : normalizedBlacklist) {
                        if (normalizedLower.contains(blacklistEntry) || blacklistEntry.contains(normalizedLower)) {
                            reason = PREDICTABLE_ENDING;
                            break;
                        }
                    }
                    if (reason == null) {
                        seenNormalized.add(normalized);
                    }
                }
            }
            reasons[entry.index()] = reason;
        }

        // Rule 4: REPEATED_PREFIX — post-pass over pre-accepted entries
        // Entries with fewer than prefixWords words are exempt from this rule.
        LinkedHashMap<String, List<CandidateEntry>> groups = new LinkedHashMap<>();
        for (CandidateEntry entry : entries) {
            if (reasons[entry.index()] != null) continue;
            String key = openingKey(entry.punchline(), properties.prefixWords());
            // key has at most prefixWords words; if fewer, the punchline is too short → exempt
            String[] keyWords = key.isEmpty() ? new String[0] : key.split(" ");
            if (keyWords.length < properties.prefixWords()) continue;
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
        }

        for (List<CandidateEntry> group : groups.values()) {
            if (group.size() <= properties.maxPerPrefix()) continue;

            // Build per-author queues in first-appearance order
            LinkedHashMap<String, List<CandidateEntry>> byAuthor = new LinkedHashMap<>();
            for (CandidateEntry entry : group) {
                byAuthor.computeIfAbsent(entry.technique(), k -> new ArrayList<>()).add(entry);
            }

            // Round-robin: each round takes the next unused candidate from each author in turn
            LinkedHashSet<Integer> survivorIndices = new LinkedHashSet<>();
            List<String> authorOrder = new ArrayList<>(byAuthor.keySet());
            int[] authorPtrs = new int[authorOrder.size()];

            outer:
            while (survivorIndices.size() < properties.maxPerPrefix()) {
                boolean advanced = false;
                for (int i = 0; i < authorOrder.size(); i++) {
                    if (survivorIndices.size() >= properties.maxPerPrefix()) break outer;
                    List<CandidateEntry> authorEntries = byAuthor.get(authorOrder.get(i));
                    if (authorPtrs[i] < authorEntries.size()) {
                        survivorIndices.add(authorEntries.get(authorPtrs[i]++).index());
                        advanced = true;
                    }
                }
                if (!advanced) break;
            }

            for (CandidateEntry entry : group) {
                if (!survivorIndices.contains(entry.index())) {
                    reasons[entry.index()] = REPEATED_PREFIX;
                }
            }
        }

        return reasons;
    }

    /**
     * Variant for wide-mode pipeline: filters already-persisted GenerationCandidate rows.
     * Accepted candidates are returned as-is (no new DB row). Rejected ones are updated
     * in place via markRejected instead of creating duplicate rows.
     */
    FilterResult filterExisting(List<GenerationCandidate> candidates, List<String> predictableEndings) {
        if (candidates.isEmpty()) {
            return new FilterResult(List.of());
        }

        List<String> normalizedBlacklist = predictableEndings.stream()
                .map(e -> TextNormalizer.normalize(e).toLowerCase())
                .filter(s -> !s.isEmpty())
                .toList();

        List<CandidateEntry> entries = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            GenerationCandidate c = candidates.get(i);
            entries.add(new CandidateEntry(i, c.getPunchline(), c.getTechnique()));
        }

        String[] reasons = applyAllRules(entries, normalizedBlacklist);

        List<FilteredCandidate> results = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            GenerationCandidate candidate = candidates.get(i);
            String reason = reasons[i];
            GenerationCandidate result;
            if (reason != null) {
                result = candidateService.markRejected(candidate.getId(), STAGE, reason);
            } else {
                result = candidate;
            }
            results.add(new FilteredCandidate(result, reason));
        }

        return new FilterResult(List.copyOf(results));
    }

    FilterResult filter(List<CandidateInput> candidates, List<String> predictableEndings) {
        if (candidates.isEmpty()) {
            return new FilterResult(List.of());
        }

        List<String> normalizedBlacklist = predictableEndings.stream()
                .map(e -> TextNormalizer.normalize(e).toLowerCase())
                .filter(s -> !s.isEmpty())
                .toList();

        List<CandidateEntry> entries = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            CandidateInput input = candidates.get(i);
            entries.add(new CandidateEntry(i, input.punchline(), input.technique()));
        }

        String[] reasons = applyAllRules(entries, normalizedBlacklist);

        List<FilteredCandidate> results = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            CandidateInput input = candidates.get(i);
            String reason = reasons[i];
            GenerationCandidate saved;
            if (reason != null) {
                saved = candidateService.saveRejected(
                        input.generationId(), input.punchline(), input.technique(),
                        input.provider(), input.model(), input.promptVersion(),
                        STAGE, reason);
            } else {
                saved = candidateService.save(
                        input.generationId(), input.punchline(), input.technique(),
                        input.provider(), input.model(), input.promptVersion());
            }
            results.add(new FilteredCandidate(saved, reason));
        }

        return new FilterResult(List.copyOf(results));
    }
}
