package com.tetherolide.ui.library;

import com.tetherolide.ui.components.TextFormat;
import java.util.ArrayList;
import java.util.List;

/** Small text helpers shared by the library widgets. */
final class LibraryText {

    private LibraryText() {
    }

    static List<String> parseTags(String raw) {
        ArrayList<String> tags = new ArrayList<String>();
        if (raw != null) {
            String[] pieces = raw.split(",");
            for (int index = 0; index < pieces.length; index++) {
                String tag = pieces[index].trim();
                if (tag.length() > 0 && !containsIgnoreCase(tags, tag)) {
                    tags.add(tag);
                }
            }
        }
        return tags;
    }

    private static boolean containsIgnoreCase(List<String> values, String target) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    static String joinTags(List<String> tags) {
        return tags == null || tags.isEmpty() ? "—" : String.join(", ", tags);
    }

    static String formatDate(long timestamp) {
        if (timestamp <= 0) {
            return "—";
        }
        return TextFormat.date(timestamp);
    }

    /** True when two field values mean the same text, ignoring surrounding space. */
    static boolean sameText(String first, String second) {
        String left = first == null ? "" : first.trim();
        String right = second == null ? "" : second.trim();
        return left.equals(right);
    }

    /** Range label for one result page, e.g. "26–50 of 120". */
    static String pageSummary(int offset, int pageItems, int count) {
        if (count == 0) {
            return "No entries";
        }
        int first = offset + 1;
        int last = Math.min(offset + pageItems, count);
        return first + "–" + last + " of " + count;
    }

    /** Arrow shown in a table header when that column is the active sort. */
    static String sortIndicator(String columnKey, String activeSort, boolean ascending) {
        if (columnKey == null || !columnKey.equals(activeSort)) {
            return "";
        }
        return ascending ? "↑" : "↓";
    }

    static String makeTitle(String text, String role) {
        if (text == null || text.trim().length() == 0) {
            return role == null || role.length() == 0 ? "Conversation message" : role + " message";
        }
        String firstLine = text.trim().split("\\R", 2)[0].trim();
        return TextFormat.truncate(firstLine, 65);
    }
}
