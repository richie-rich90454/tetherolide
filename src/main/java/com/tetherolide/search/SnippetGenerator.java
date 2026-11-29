package com.tetherolide.search;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Builds a length-bounded snippet centered on the first matching term. */
final class SnippetGenerator {

    private static final int CONTEXT_CHARS = 40;
    private static final int ELLIPSIS_LENGTH = 3;

    private SnippetGenerator() {
    }

    static String create(String text, ArrayList<String> queryTerms, int maxLength) {
        if (text == null || text.length() == 0 || maxLength <= 0) {
            return "";
        }
        HashSet<String> wanted = new HashSet<String>(queryTerms);
        List<TokenSpan> spans = SearchTokenizer.spans(text);
        int anchor = 0;
        for (int index = 0; index < spans.size(); index++) {
            if (wanted.contains(spans.get(index).getTerm())) {
                anchor = spans.get(index).getStart();
                break;
            }
        }
        int start = Math.max(0, anchor - CONTEXT_CHARS);
        int end = Math.min(text.length(), start + maxLength);
        boolean hasPrefix = start > 0;
        boolean hasSuffix = end < text.length();
        int markerCost = 0;
        if (hasPrefix) {
            markerCost += ELLIPSIS_LENGTH;
        }
        if (hasSuffix) {
            markerCost += ELLIPSIS_LENGTH;
        }
        end = Math.min(text.length(), start + Math.max(0, maxLength - markerCost));
        hasSuffix = end < text.length();
        StringBuilder result = new StringBuilder(maxLength);
        if (hasPrefix) {
            result.append("...");
        }
        result.append(text, start, end);
        if (hasSuffix) {
            result.append("...");
        }
        return result.toString();
    }
}
