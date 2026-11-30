package com.tetherolide.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Unicode-aware normalization and term tokenization shared by indexing and search. */
public final class SearchTokenizer {

    private SearchTokenizer() {
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD);
        StringBuilder builder = new StringBuilder(decomposed.length());
        for (int index = 0; index < decomposed.length(); index++) {
            char current = decomposed.charAt(index);
            int type = Character.getType(current);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) {
                continue;
            }
            builder.append(current);
        }
        // One lowercase pass after diacritic removal keeps "Café" and "cafe" identical.
        return builder.toString().toLowerCase(Locale.ROOT);
    }

    public static List<TokenSpan> spans(String text) {
        ArrayList<TokenSpan> spans = new ArrayList<TokenSpan>();
        if (text == null) {
            return spans;
        }
        int start = -1;
        for (int index = 0; index <= text.length(); index++) {
            boolean wordCharacter = index < text.length()
                    && Character.isLetterOrDigit(text.charAt(index));
            if (wordCharacter && start < 0) {
                start = index;
            } else if (!wordCharacter && start >= 0) {
                String term = normalize(text.substring(start, index));
                if (term.length() > 0) {
                    spans.add(new TokenSpan(term, start, index));
                }
                start = -1;
            }
        }
        return spans;
    }

    public static ArrayList<String> terms(String text) {
        ArrayList<String> terms = new ArrayList<String>();
        List<TokenSpan> spans = spans(text);
        for (int index = 0; index < spans.size(); index++) {
            terms.add(spans.get(index).getTerm());
        }
        return terms;
    }
}
