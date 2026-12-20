package pl.bankzartow.post;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.TextNormalizer;

/**
 * Checks that the leading numeral of a punchline agrees in grammatical case with
 * the question type detected in the joke's intro.
 *
 * <p>Covers only the wide-mode pipeline (intro available). Classic mode skips this
 * check (intro passed as null → always returns null).
 *
 * <p>Detection heuristics (simple regex, Polish):
 * <ul>
 *   <li>"Ile X potrzeba/trzeba..." → genitive (dopełniacz) required</li>
 *   <li>"Ile X widzisz/masz/zobaczysz..." → accusative (biernik) required</li>
 *   <li>No recognized pattern → no case required (null returned)</li>
 * </ul>
 */
@Component
class GrammarAgreementValidator {

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}\\s]+");

    private static final Pattern GENITIVE_INTRO =
            Pattern.compile("(?i)\\bile\\b.*?\\b(potrzeba|trzeba)\\b");

    private static final Pattern ACCUSATIVE_INTRO =
            Pattern.compile("(?i)\\bile\\b.*?\\b(widzisz|masz|zobaczysz)\\b");

    // Genitive (dopełniacz) forms of numerals 0–5
    private static final Set<String> GENITIVE_NUMERALS = Set.of(
            "żadnej", "zadnej",
            "jednej",
            "dwóch", "dwoch",
            "trzech",
            "czterech",
            "pięciu", "pieciu"
    );

    // Accusative (biernik) forms of numerals 0–5
    private static final Set<String> ACCUSATIVE_NUMERALS = Set.of(
            "żadna", "zadna", "żadną", "zadną",
            "jedna", "jedną",
            "dwie",
            "trzy",
            "cztery",
            "pięć", "piec"
    );

    private static final Set<String> ALL_NUMERALS;

    static {
        Set<String> all = new HashSet<>(GENITIVE_NUMERALS);
        all.addAll(ACCUSATIVE_NUMERALS);
        ALL_NUMERALS = Set.copyOf(all);
    }

    /**
     * Returns {@code "GRAMMAR_MISMATCH"} when the leading numeral of {@code punchline} is in
     * the wrong grammatical case for the question type detected in {@code intro}. Returns
     * {@code null} when: intro is null/blank, no recognized question pattern is found, the
     * punchline has no leading numeral, or the case matches.
     */
    String checkNumeralCase(String intro, String punchline) {
        if (intro == null || punchline == null) {
            return null;
        }

        Set<String> requiredNumerals = detectRequiredCase(intro);
        if (requiredNumerals == null) {
            return null;
        }

        String firstWord = extractFirstWord(punchline);
        if (firstWord.isEmpty() || !ALL_NUMERALS.contains(firstWord)) {
            return null;
        }

        return requiredNumerals.contains(firstWord) ? null : "GRAMMAR_MISMATCH";
    }

    private Set<String> detectRequiredCase(String intro) {
        if (GENITIVE_INTRO.matcher(intro).find()) {
            return GENITIVE_NUMERALS;
        }
        if (ACCUSATIVE_INTRO.matcher(intro).find()) {
            return ACCUSATIVE_NUMERALS;
        }
        return null;
    }

    private static String extractFirstWord(String punchline) {
        String normalized = TextNormalizer.normalize(punchline).toLowerCase();
        String stripped = NON_WORD.matcher(normalized).replaceAll(" ").strip();
        if (stripped.isEmpty()) {
            return "";
        }
        return stripped.split("\\s+")[0];
    }
}
