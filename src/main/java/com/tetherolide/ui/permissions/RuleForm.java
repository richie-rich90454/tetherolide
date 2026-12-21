package com.tetherolide.ui.permissions;

/** Pure input rules for the compact permission rule form. */
public final class RuleForm {

    /** Message shown when the priority field is not a whole number. */
    public static final String PRIORITY_PROBLEM = "Priority must be a whole number.";

    private RuleForm() {
    }

    /** Returns the priority problem, or null when the text is a whole number. */
    public static String validatePriority(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.length() == 0) {
            return PRIORITY_PROBLEM;
        }
        try {
            Integer.parseInt(text);
        } catch (NumberFormatException error) {
            return PRIORITY_PROBLEM;
        }
        // why: null means the priority text is a whole number.
        return null;
    }

    /** Parses a priority that {@link #validatePriority(String)} accepted. */
    public static int parsePriority(String raw) {
        return Integer.parseInt(raw.trim());
    }

    /** Trims a pattern field; an empty field means "match anything". */
    public static String pattern(String raw) {
        String text = raw == null ? "" : raw.trim();
        return text.length() == 0 ? "*" : text;
    }
}
