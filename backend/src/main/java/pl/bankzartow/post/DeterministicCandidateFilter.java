package pl.bankzartow.post;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.TextNormalizer;

@Component
class DeterministicCandidateFilter {

    // Priority order for rejection rules — first matching rule decides, subsequent rules skipped:
    // 1. TOO_LONG — raw character count exceeds maxLength
    // 2. DUPLICATE — normalized text already seen among accepted candidates in this run
    // 3. PREDICTABLE_ENDING — normalized text matches or is contained by a normalized blacklist entry
    // 4. THEME_DUPLICATE — TF cosine similarity to an earlier accepted candidate exceeds threshold
    // 5. GRAMMAR_MISMATCH — leading numeral is in the wrong case for the intro question type (wide mode only)
    static final String STAGE = "deterministic_filter";
    static final String TOO_LONG = "TOO_LONG";
    static final String DUPLICATE = "DUPLICATE";
    static final String PREDICTABLE_ENDING = "PREDICTABLE_ENDING";
    static final String THEME_DUPLICATE = "THEME_DUPLICATE";
    static final String GRAMMAR_MISMATCH = "GRAMMAR_MISMATCH";

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}\\s]+");

    // Heuristic list of Polish numerals 0–20 (common inflection forms) used to skip a
    // leading numeral when computing semantic similarity. Extend as new forms are encountered.
    private static final Set<String> LEADING_NUMERALS = Set.of(
            "zero",
            "jeden", "jedna", "jedno", "jednej", "jednym", "jedną", "jednego",
            "dwa", "dwie", "dwóch", "dwoch", "dwu", "dwaj", "dwoje",
            "trzy", "trzech", "trzem", "trzema",
            "cztery", "czterech", "czterem", "czterema",
            "pięć", "piec", "pięciu", "pieciu",
            "sześć", "szesc", "sześciu", "szesciu",
            "siedem", "siedmiu",
            "osiem", "ośmiu", "osmiu",
            "dziewięć", "dziewiec", "dziewięciu", "dziewieciu",
            "dziesięć", "dziesiec", "dziesięciu", "dziesieciu",
            "jedenaście", "jedenascie", "jedenastu",
            "dwanaście", "dwanascie", "dwunastu",
            "trzynaście", "trzynascie", "trzynastu",
            "czternaście", "czternascie", "czternastu",
            "piętnaście", "pietnascie", "pietnastu",
            "szesnaście", "szesnascie", "szesnastu",
            "siedemnaście", "siedemnascie", "siedemnastu",
            "osiemnaście", "osiemnascie", "osiemnastu",
            "dziewiętnaście", "dziewietnascie", "dziewietnastu",
            "dwadzieścia", "dwadziescia", "dwudziestu",
            "żaden", "żadna", "żadne", "żadnej", "żadnego", "żadnemu",
            "zadnej", "zadna", "zadne", "zadnego" // without-diacritics variants
    );

    private final GenerationCandidateService candidateService;
    private final FilterProperties properties;
    private final GrammarAgreementValidator grammarValidator = new GrammarAgreementValidator();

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
     * Tokenizes a punchline for semantic similarity: normalize, lowercase, strip punctuation,
     * split into words, then skip the first token when it is a Polish leading numeral
     * (e.g. "Dwie:", "Żadnej.", "Jedną."). Leading numerals carry no thematic content and
     * would otherwise cause punchlines with different motifs to cluster together.
     * Decision: winner = first in input order, because compositeScore is not available at
     * this pipeline stage (Critic runs after the filter). Score-based selection can be added
     * when T-102 integrates scoring earlier in the pipeline.
     */
    static List<String> semanticTokens(String punchline) {
        String normalized = TextNormalizer.normalize(punchline).toLowerCase();
        String stripped = NON_WORD.matcher(normalized).replaceAll(" ").strip();
        if (stripped.isEmpty()) {
            return List.of();
        }
        String[] words = stripped.split("\\s+");
        int start = (words.length > 0 && LEADING_NUMERALS.contains(words[0])) ? 1 : 0;
        if (start >= words.length) {
            return List.of();
        }
        return List.of(Arrays.copyOfRange(words, start, words.length));
    }

    static Map<String, Integer> tfVector(List<String> tokens) {
        Map<String, Integer> tf = new HashMap<>();
        for (String t : tokens) {
            tf.merge(t, 1, Integer::sum);
        }
        return tf;
    }

    static double cosineSimilarity(Map<String, Integer> a, Map<String, Integer> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        double dot = 0.0;
        for (Map.Entry<String, Integer> e : a.entrySet()) {
            Integer bVal = b.get(e.getKey());
            if (bVal != null) {
                dot += (double) e.getValue() * bVal;
            }
        }
        double normA = 0.0;
        for (int v : a.values()) normA += (double) v * v;
        double normB = 0.0;
        for (int v : b.values()) normB += (double) v * v;
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * Applies all five filter rules to entries and returns a parallel array of rejection reasons
     * (null means accepted). Rules 1–3 and 5 run sequentially per entry; rule 4 runs as a
     * post-pass over the pre-accepted entries. Rule 5 (GRAMMAR_MISMATCH) requires intro and
     * is skipped when intro is null (classic mode).
     */
    private String[] applyAllRules(List<CandidateEntry> entries, List<String> normalizedBlacklist,
                                    String intro) {
        String[] reasons = new String[entries.size()];

        // Rules 1–3 and 5: sequential per entry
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
                        reason = grammarValidator.checkNumeralCase(intro, punchline);
                    }
                    if (reason == null) {
                        seenNormalized.add(normalized);
                    }
                }
            }
            reasons[entry.index()] = reason;
        }

        // Rule 4: THEME_DUPLICATE — semantic dedup using TF cosine similarity.
        // Greedy clustering: each pre-accepted entry is assigned to the first existing cluster
        // whose representative has cosine(tf(entry), tf(rep)) >= threshold. The representative
        // (and winner) is always the first entry of the cluster in input order. All other members
        // of a cluster are rejected with THEME_DUPLICATE: <first 40 chars of winner punchline>.
        List<CandidateEntry> preAccepted = new ArrayList<>();
        for (CandidateEntry entry : entries) {
            if (reasons[entry.index()] == null) {
                preAccepted.add(entry);
            }
        }

        Map<Integer, Map<String, Integer>> tfVectors = new HashMap<>();
        for (CandidateEntry entry : preAccepted) {
            tfVectors.put(entry.index(), tfVector(semanticTokens(entry.punchline())));
        }

        List<CandidateEntry> clusterReps = new ArrayList<>();
        int[] entryCluster = new int[entries.size()];

        for (CandidateEntry entry : preAccepted) {
            Map<String, Integer> entryTf = tfVectors.get(entry.index());
            int matchedCluster = -1;
            for (int ci = 0; ci < clusterReps.size(); ci++) {
                Map<String, Integer> repTf = tfVectors.get(clusterReps.get(ci).index());
                if (cosineSimilarity(entryTf, repTf) >= properties.semanticSimilarityThreshold()) {
                    matchedCluster = ci;
                    break;
                }
            }
            if (matchedCluster == -1) {
                matchedCluster = clusterReps.size();
                clusterReps.add(entry);
            }
            entryCluster[entry.index()] = matchedCluster;
        }

        for (CandidateEntry entry : preAccepted) {
            CandidateEntry winner = clusterReps.get(entryCluster[entry.index()]);
            if (winner.index() != entry.index()) {
                String winnerText = winner.punchline();
                String excerpt = winnerText.substring(0, Math.min(40, winnerText.length()));
                reasons[entry.index()] = THEME_DUPLICATE + ": " + excerpt;
            }
        }

        return reasons;
    }

    /**
     * Variant for wide-mode pipeline: filters already-persisted GenerationCandidate rows.
     * Accepted candidates are returned as-is (no new DB row). Rejected ones are updated
     * in place via markRejected instead of creating duplicate rows.
     *
     * @param intro the joke's intro text, used for grammar case validation (Rule 5)
     */
    FilterResult filterExisting(List<GenerationCandidate> candidates, List<String> predictableEndings,
                                 String intro) {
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

        String[] reasons = applyAllRules(entries, normalizedBlacklist, intro);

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

        String[] reasons = applyAllRules(entries, normalizedBlacklist, null);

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
