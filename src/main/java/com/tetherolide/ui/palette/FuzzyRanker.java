package com.tetherolide.ui.palette;

import java.util.ArrayList;
import java.util.List;

/** Deterministic fuzzy scoring and bounded ranking for palette entries. */
public final class FuzzyRanker {

    /** Hard cap on rows the palette may show. */
    public static final int MAX_RESULTS = 50;

    private FuzzyRanker() {
    }

    /**
     * Scores one candidate against a query. Higher is better and -1 means no match.
     * The same inputs always produce the same score.
     */
    public static int score(String query, String candidate) {
        String q = PaletteQuery.normalize(query);
        String c = PaletteQuery.normalize(candidate);
        if (q.length() == 0) {
            return 0;
        }
        if (c.length() == 0) {
            return -1;
        }
        if (c.equals(q)) {
            return 1000;
        }
        if (c.startsWith(q)) {
            return 900 - Math.min(90, c.length() - q.length());
        }
        int direct = c.indexOf(q);
        if (direct >= 0) {
            int bonus = isBoundary(c, direct) ? 40 : 0;
            return 700 + bonus - Math.min(100, direct);
        }
        return subsequenceScore(q, c);
    }

    private static int subsequenceScore(String q, String c) {
        int score = 300;
        int from = 0;
        int previous = -2;
        for (int index = 0; index < q.length(); index++) {
            int found = c.indexOf(q.charAt(index), from);
            if (found < 0) {
                return -1;
            }
            if (found == previous + 1) {
                score += 8;
            }
            if (isBoundary(c, found)) {
                score += 12;
            }
            score -= Math.min(10, found - from);
            previous = found;
            from = found + 1;
        }
        score -= Math.min(100, c.length() - q.length());
        return Math.max(1, score);
    }

    private static boolean isBoundary(String value, int index) {
        if (index == 0) {
            return true;
        }
        char before = value.charAt(index - 1);
        return before == ' ' || before == '-' || before == '_' || before == '/'
                || before == '.';
    }

    /**
     * Returns at most {@code max} entries (never more than {@link #MAX_RESULTS}),
     * best match first. Equal scores keep their original order.
     */
    public static ArrayList<PaletteEntry> rank(String query, List<PaletteEntry> entries,
                                               int max) {
        ArrayList<PaletteEntry> ranked = new ArrayList<PaletteEntry>();
        if (entries == null) {
            return ranked;
        }
        int limit = max;
        if (limit > MAX_RESULTS) {
            limit = MAX_RESULTS;
        }
        if (limit <= 0) {
            return ranked;
        }
        int size = entries.size();
        int[] scores = new int[size];
        int[] order = new int[size];
        int count = 0;
        for (int index = 0; index < size; index++) {
            PaletteEntry entry = entries.get(index);
            if (entry == null) {
                continue;
            }
            int labelScore = score(query, entry.getLabel());
            int detailScore = score(query, entry.getDetail()) - 100;
            int best = labelScore > detailScore ? labelScore : detailScore;
            if (best < 0) {
                continue;
            }
            scores[count] = best;
            order[count] = index;
            count++;
        }
        // Stable insertion sort: only strictly better scores move ahead.
        for (int index = 1; index < count; index++) {
            int keyScore = scores[index];
            int keyOrder = order[index];
            int position = index - 1;
            while (position >= 0 && scores[position] < keyScore) {
                scores[position + 1] = scores[position];
                order[position + 1] = order[position];
                position--;
            }
            scores[position + 1] = keyScore;
            order[position + 1] = keyOrder;
        }
        int resultCount = count < limit ? count : limit;
        for (int index = 0; index < resultCount; index++) {
            ranked.add(entries.get(order[index]));
        }
        return ranked;
    }
}
