package com.cjd.ziijhaydupe;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns a file name into a comparison key so that copies of the
 * same file group together even when their names were decorated
 * differently: "1. Example.mp3", "01 - Example.mp3",
 * "Example (1).mp3" and "Example - Copy.mp3" all become
 * "example" + ".mp3".
 *
 * Pure Java (no Android imports) so it can be unit-tested on a
 * desktop JVM — see desktop-test/.
 */
public final class NameNormalizer {

    private NameNormalizer() {}

    // Leading index decorations: "1.", "01 -", "1)", "01_", "[1]",
    // "(1) ", "1 -", "003 ". Only stripped when a separator or a
    // bracket follows the digits, so "7years.mp3" keeps its 7 and
    // "1989.mp3" (a song actually called 1989) is left alone.
    private static final Pattern LEADING_INDEX = Pattern.compile(
            "^\\s*(?:\\[\\s*\\d{1,4}\\s*\\]|\\(\\s*\\d{1,4}\\s*\\)"
                    + "|\\d{1,4}\\s*[.)\\]\\-–—_:]+|\\d{1,4}\\s+-)\\s*");

    // Copy markers anywhere at the end or the start:
    // "(1)", "[2]", "- Copy", " (copy)", "_copy", "copy of",
    // "Copy of", "- copy 2", " (copy 3)".
    private static final Pattern COPY_SUFFIX = Pattern.compile(
            "(?:[\\s._\\-–—]*\\(\\s*(?:copy\\s*)?\\d*\\s*\\)"
                    + "|[\\s._\\-–—]*\\[\\s*(?:copy\\s*)?\\d*\\s*\\]"
                    + "|[\\s._\\-–—]+copy(?:\\s*\\d+)?"
                    + "|[\\s._\\-–—]+\\(\\d+\\)"
                    + ")\\s*$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern COPY_PREFIX = Pattern.compile(
            "^\\s*copy\\s+of\\s+", Pattern.CASE_INSENSITIVE);

    private static final Pattern SEPARATORS =
            Pattern.compile("[_\\-–—.]+");
    private static final Pattern WHITESPACE =
            Pattern.compile("\\s+");

    /** Lowercase extension including the dot, or "" if none. */
    public static String extensionOf(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        // A leading dot (".nomedia") is not an extension.
        if (dot <= 0 || dot == fileName.length() - 1) return "";
        String ext = fileName.substring(dot).toLowerCase(Locale.ROOT);
        // Extensions are short and alphanumeric; anything else is
        // part of the name ("my.file.name" style names with long
        // tails still count, but spaces disqualify).
        if (ext.length() > 12 || ext.contains(" ")) return "";
        return ext;
    }

    /** File name without its extension. */
    public static String baseOf(String fileName) {
        if (fileName == null) return "";
        String ext = extensionOf(fileName);
        return ext.isEmpty()
                ? fileName
                : fileName.substring(0, fileName.length() - ext.length());
    }

    /**
     * The normalized comparison key for the base name.
     * Repeatedly strips index/copy decorations (a name can carry
     * several: "01. Example (1) - Copy"), then folds separators.
     */
    public static String normalizeBase(String fileName) {
        // NFC so the same visible name stored composed vs
        // decomposed still compares equal.
        String base = baseOf(java.text.Normalizer.normalize(
                fileName == null ? "" : fileName.trim(),
                java.text.Normalizer.Form.NFC));
        String prev;
        int guard = 0;
        do {
            prev = base;
            base = COPY_PREFIX.matcher(base).replaceFirst("");
            base = LEADING_INDEX.matcher(base).replaceFirst("");
            base = COPY_SUFFIX.matcher(base).replaceFirst("");
        } while (!base.equals(prev) && ++guard < 6);

        base = base.toLowerCase(Locale.ROOT);
        base = SEPARATORS.matcher(base).replaceAll(" ");
        base = WHITESPACE.matcher(base).replaceAll(" ").trim();
        // Names that were only decorations ("1.mp3", "(1).mp3")
        // fall back to their raw base so they can still group.
        if (base.isEmpty()) {
            base = WHITESPACE.matcher(
                    SEPARATORS.matcher(
                            baseOf(fileName == null ? "" : fileName.trim())
                                    .toLowerCase(Locale.ROOT))
                            .replaceAll(" "))
                    .replaceAll(" ").trim();
        }
        return base;
    }

    /**
     * The name with only its leading track/index number removed,
     * preserving the rest exactly (inner dots and parentheses
     * included): "42. R.E.M.mp3" becomes "R.E.M.mp3". Returns
     * null when the name has no leading number to remove.
     */
    public static String cleanedName(String fileName) {
        if (fileName == null) return null;
        String name = fileName.trim();
        String ext = extensionOf(name);
        String base = baseOf(name);
        java.util.regex.Matcher m = LEADING_INDEX.matcher(base);
        if (!m.find() || m.start() != 0) return null;
        String rest = base.substring(m.end()).trim();
        if (rest.isEmpty()) return null;
        return rest + ext;
    }

    /**
     * The fully cleaned name: leading track numbers, "Copy of"
     * prefixes and copy marks ("(2)", " - Copy", " (copy 3)")
     * all removed, the rest preserved exactly:
     * "01. Example(2).mp3" becomes "Example.mp3",
     * "42. R.E.M (1).mp3" becomes "R.E.M.mp3". Returns null
     * when the name is already clean.
     */
    public static String fullCleanName(String fileName) {
        if (fileName == null) return null;
        String name = fileName.trim();
        String ext = extensionOf(name);
        String base = baseOf(name);
        String prev;
        int guard = 0;
        do {
            prev = base;
            base = COPY_PREFIX.matcher(base).replaceFirst("");
            base = LEADING_INDEX.matcher(base).replaceFirst("");
            base = COPY_SUFFIX.matcher(base).replaceFirst("");
            base = base.trim();
        } while (!base.equals(prev) && ++guard < 6);
        if (base.isEmpty()) return null;
        String cleaned = base + ext;
        return cleaned.equals(name) ? null : cleaned;
    }

    // Trailing copy number: "Example(1)", "Example (2)",
    // "Example [10]", "Example (copy 3)", "Example - Copy (2)",
    // "Example - Copy 2", "Example - Copy" (no number = 1).
    private static final Pattern COPY_NUMBER_PAREN = Pattern.compile(
            "[\\(\\[]\\s*(?:copy\\s*)?(\\d+)\\s*[\\)\\]]\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COPY_NUMBER_WORD = Pattern.compile(
            "[\\s._\\-–—]+copy(?:\\s*\\(?\\s*(\\d+)\\s*\\)?)?\\s*$",
            Pattern.CASE_INSENSITIVE);

    // Leading track/index number: "1. Example", "33. Example",
    // "01 - Example", "[7] Example". A separator or bracket must
    // follow the digits, so "1989" and "7years" stay 0.
    private static final Pattern LEADING_NUMBER = Pattern.compile(
            "^\\s*(?:\\[\\s*(\\d{1,4})\\s*\\]"
                    + "|\\(\\s*(\\d{1,4})\\s*\\)"
                    + "|(\\d{1,4})\\s*[.)\\]\\-\u2013\u2014_:]+"
                    + "|(\\d{1,4})\\s+-)");

    /**
     * The copy number of a name, for the "latest copy" keeper
     * rule. A trailing copy mark wins when present:
     * "Example(10).mp3" is 10 (numeric, so it beats
     * "Example(2).mp3") and "Example - Copy.mp3" is 1. With no
     * trailing mark, a leading track number counts instead:
     * "33. Example.mp3" is 33, so it beats "7. Example.mp3" and
     * plain "Example.mp3" (0).
     */
    public static long copyNumber(String fileName) {
        if (fileName == null) return 0;
        String base = baseOf(fileName.trim());
        java.util.regex.Matcher m = COPY_NUMBER_PAREN.matcher(base);
        if (m.find()) return parseCopyNumber(m.group(1));
        m = COPY_NUMBER_WORD.matcher(base);
        if (m.find()) {
            return m.group(1) == null
                    ? 1 : parseCopyNumber(m.group(1));
        }
        m = LEADING_NUMBER.matcher(base);
        if (m.find()) {
            for (int i = 1; i <= 4; i++) {
                if (m.group(i) != null) {
                    return parseCopyNumber(m.group(i));
                }
            }
        }
        return 0;
    }

    private static long parseCopyNumber(String digits) {
        // Cap absurd numbers ("Song (20240101)") so parsing can
        // never overflow; anything this large still ranks highest.
        String d = digits.replaceFirst("^0+(?!$)", "");
        if (d.length() > 9) return 999999999L;
        try {
            return Long.parseLong(d);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * How "clean" a name is, for choosing the keeper: 0 is a plain
     * name, higher means more decoration (index prefix, copy
     * suffix, underscores). Lower is better.
     */
    public static int decorationScore(String fileName) {
        if (fileName == null) return 99;
        String base = baseOf(fileName.trim());
        int score = 0;
        if (LEADING_INDEX.matcher(base).find()) score += 2;
        if (COPY_SUFFIX.matcher(base).find()) score += 3;
        if (COPY_PREFIX.matcher(base).find()) score += 3;
        if (base.contains("_")) score += 1;
        return score;
    }
}
