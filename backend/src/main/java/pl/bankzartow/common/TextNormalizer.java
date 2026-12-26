package pl.bankzartow.common;

import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Cleans up text typed on a phone without changing its line structure,
 * because line breaks carry meaning in jokes (limericks, setup and punchline).
 */
public final class TextNormalizer {

    private static final Pattern HORIZONTAL_WHITESPACE = Pattern.compile("[ \\t\\x0B\\f\\u00A0]+");

    private TextNormalizer() {
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.lines()
                .map(line -> HORIZONTAL_WHITESPACE.matcher(line).replaceAll(" ").strip())
                .collect(Collectors.joining("\n"))
                .strip();
    }

    /**
     * Normalizes a tag name: collapses all whitespace (including newlines) to a
     * single space, strips leading/trailing whitespace, and lowercases. Tags are
     * single-label identifiers so newlines are folded rather than preserved.
     */
    public static String normalizeTagName(String raw) {
        if (raw == null) {
            return "";
        }
        String singleLine = normalize(raw).replace('\n', ' ');
        return HORIZONTAL_WHITESPACE.matcher(singleLine).replaceAll(" ").strip().toLowerCase();
    }
}
