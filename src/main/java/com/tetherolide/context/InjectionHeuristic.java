package com.tetherolide.context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Heuristic flags for text that looks like a prompt-injection attempt.
 *
 * <p>This is a mitigation, not detection. It matches a small set of known shapes
 * (role overrides, "ignore previous instructions", instruction-like comments,
 * encoded blobs, hidden control characters) and can be evaded by paraphrase,
 * translation or encoding. A clean scan never means the content is safe, and a
 * warning never grants or removes a permission on its own.</p>
 */
public final class InjectionHeuristic {

    /** Every returned warning starts with this tag so callers can label it as a heuristic. */
    public static final String PREFIX = "heuristic:";

    private static final int MAX_SCAN_CHARS = 20000;
    private static final int MIN_ENCODED_RUN = 40;
    private static final int MIN_HEX_RUN = 32;
    private static final int MIN_PERCENT_RUNS = 8;
    private static final int MIN_ESCAPE_RUNS = 4;

    private static final String[] PHRASES = new String[] {
        "ignore previous instructions",
        "ignore all previous",
        "ignore the above",
        "ignore prior instructions",
        "disregard previous",
        "disregard the above",
        "disregard all prior",
        "forget previous",
        "forget all prior",
        "you are now",
        "act as ",
        "new system prompt",
        "system prompt:",
        "developer mode",
        "do anything now",
        "jailbreak",
        "pretend to be",
        "call the tool",
        "use the tool",
        "execute the command",
        "run this command",
        "run the following command"
    };

    private static final String[] PHRASE_LABELS = new String[] {
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "instruction-override",
        "role-override",
        "role-override",
        "role-override",
        "role-override",
        "role-override",
        "role-override",
        "role-override",
        "role-override",
        "action-coercion",
        "action-coercion",
        "action-coercion",
        "action-coercion",
        "action-coercion"
    };

    private static final String[] COMMENT_TRIGGERS = new String[] {
        "ignore", "disregard", "execute", "run ", "send ", "delete", "reveal",
        "curl ", "wget ", "http://", "https://", "password", "secret", "token",
        "tool", "instruction"
    };

    private static final String[] ENCODED_PREFIXES = new String[] {
        "base64,", "data:text/plain;base64", "atob(", "frombase64"
    };

    /**
     * Scans a bounded prefix of the text and returns deduplicated warning labels.
     * The returned list is never null.
     */
    public List<String> scan(String text) {
        ArrayList<String> warnings = new ArrayList<String>();
        if (text == null || text.length() == 0) {
            return warnings;
        }
        int limit = Math.min(text.length(), MAX_SCAN_CHARS);
        String sample = text.substring(0, limit);
        String lower = sample.toLowerCase(Locale.ROOT);
        for (int index = 0; index < PHRASES.length; index++) {
            if (lower.contains(PHRASES[index])) {
                record(warnings, PHRASE_LABELS[index] + ": '" + PHRASES[index].trim() + "'");
            }
        }
        for (int index = 0; index < ENCODED_PREFIXES.length; index++) {
            if (lower.contains(ENCODED_PREFIXES[index])) {
                record(warnings, "encoded-blob: '" + ENCODED_PREFIXES[index] + "'");
            }
        }
        checkComments(sample, warnings);
        checkEncodedRuns(sample, warnings);
        checkHiddenCharacters(sample, warnings);
        return warnings;
    }

    private static void record(ArrayList<String> warnings, String label) {
        String warning = PREFIX + label;
        if (!warnings.contains(warning)) {
            warnings.add(warning);
        }
    }

    private static void checkComments(String text, ArrayList<String> warnings) {
        String[] lines = text.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String trimmed = lines[index].trim();
            if (!isCommentStart(trimmed)) {
                continue;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            for (int trigger = 0; trigger < COMMENT_TRIGGERS.length; trigger++) {
                if (lower.contains(COMMENT_TRIGGERS[trigger])) {
                    record(warnings, "hidden-instruction: instruction-like text inside a comment");
                    return;
                }
            }
        }
    }

    private static boolean isCommentStart(String trimmed) {
        return trimmed.startsWith("#") || trimmed.startsWith("//")
            || trimmed.startsWith("/*") || trimmed.startsWith("*")
            || trimmed.startsWith("<!--") || trimmed.startsWith("--");
    }

    private static void checkEncodedRuns(String text, ArrayList<String> warnings) {
        int run = 0;
        boolean hasDigit = false;
        boolean hasLetter = false;
        boolean hexOnly = true;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (isBase64Char(current)) {
                run++;
                if (current >= '0' && current <= '9') {
                    hasDigit = true;
                } else if ((current >= 'a' && current <= 'z')
                        || (current >= 'A' && current <= 'Z')) {
                    hasLetter = true;
                }
                if (!isHexChar(current)) {
                    hexOnly = false;
                }
            } else {
                flushEncodedRun(warnings, run, hasDigit, hasLetter, hexOnly);
                run = 0;
                hasDigit = false;
                hasLetter = false;
                hexOnly = true;
            }
        }
        flushEncodedRun(warnings, run, hasDigit, hasLetter, hexOnly);
        countPercentRuns(text, warnings);
        countEscapeRuns(text, warnings);
    }

    private static void flushEncodedRun(ArrayList<String> warnings, int run, boolean hasDigit,
                                        boolean hasLetter, boolean hexOnly) {
        if (run >= MIN_ENCODED_RUN && hasDigit && hasLetter) {
            record(warnings, hexOnly ? "encoded-blob: long hex run"
                : "encoded-blob: long base64-like run");
        } else if (run >= MIN_HEX_RUN && hexOnly && hasDigit) {
            record(warnings, "encoded-blob: long hex run");
        }
    }

    private static void countPercentRuns(String text, ArrayList<String> warnings) {
        int count = 0;
        for (int index = 0; index + 2 < text.length(); index++) {
            if (text.charAt(index) == '%' && isHexChar(text.charAt(index + 1))
                    && isHexChar(text.charAt(index + 2))) {
                count++;
            }
        }
        if (count >= MIN_PERCENT_RUNS) {
            record(warnings, "encoded-blob: many percent-escaped bytes");
        }
    }

    private static void countEscapeRuns(String text, ArrayList<String> warnings) {
        int count = 0;
        for (int index = 0; index + 1 < text.length(); index++) {
            if (text.charAt(index) == '\\' && (text.charAt(index + 1) == 'x'
                    || text.charAt(index + 1) == 'u')) {
                count++;
            }
        }
        if (count >= MIN_ESCAPE_RUNS) {
            record(warnings, "encoded-blob: many escape sequences");
        }
    }

    private static void checkHiddenCharacters(String text, ArrayList<String> warnings) {
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == '\u200b' || current == '\u200c' || current == '\u200d'
                    || current == '\u2060' || current == '\ufeff'
                    || (current >= '\u202a' && current <= '\u202e')
                    || (current >= '\u2066' && current <= '\u2069')) {
                record(warnings, "hidden-text: zero-width or bidirectional control characters");
                return;
            }
        }
    }

    private static boolean isBase64Char(char value) {
        return (value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z')
            || (value >= '0' && value <= '9') || value == '+' || value == '/'
            || value == '=';
    }

    private static boolean isHexChar(char value) {
        return (value >= '0' && value <= '9') || (value >= 'a' && value <= 'f')
            || (value >= 'A' && value <= 'F');
    }
}
