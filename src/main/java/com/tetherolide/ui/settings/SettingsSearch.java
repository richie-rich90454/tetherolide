package com.tetherolide.ui.settings;

import java.util.Locale;

/** Pure matching rules behind the Settings preference search field. */
public final class SettingsSearch {

    private SettingsSearch() {
    }

    /** True when the query would hide anything. A blank query shows every row. */
    public static boolean isActive(String query) {
        return normalize(query).length() > 0;
    }

    /**
     * True when every whitespace-separated term of the query appears in the
     * haystack, ignoring case. A blank query always matches; a missing haystack
     * never matches an active query.
     */
    public static boolean matches(String query, String haystack) {
        String normalizedQuery = normalize(query);
        if (normalizedQuery.length() == 0) {
            return true;
        }
        if (haystack == null) {
            return false;
        }
        String normalizedHaystack = normalize(haystack);
        String[] terms = normalizedQuery.split("\\s+");
        for (int index = 0; index < terms.length; index++) {
            if (normalizedHaystack.indexOf(terms[index]) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Lowercases and trims text so matching is case-insensitive. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT).trim();
    }
}
