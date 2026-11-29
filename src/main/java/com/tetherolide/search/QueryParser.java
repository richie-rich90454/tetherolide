package com.tetherolide.search;

import java.util.ArrayList;
import java.util.HashSet;

/** Extracts plain terms and one quoted phrase from raw query text. */
final class QueryParser {

    private QueryParser() {
    }

    static ParsedQuery parse(SearchQuery query) {
        ParsedQuery parsed = new ParsedQuery();
        parsed.setAllTermsRequired(query.isAllTermsRequired());
        String raw = query.getText();
        if (raw == null) {
            return parsed;
        }
        StringBuilder unquoted = new StringBuilder();
        ArrayList<String> extraTerms = new ArrayList<String>();
        int index = 0;
        while (index < raw.length()) {
            char current = raw.charAt(index);
            if (current != '"') {
                unquoted.append(current);
                index++;
                continue;
            }
            int closing = raw.indexOf('"', index + 1);
            if (closing < 0) {
                // An unclosed quote contributes its remaining text as ordinary terms.
                unquoted.append(raw, index + 1, raw.length());
                break;
            }
            ArrayList<String> quotedTerms = SearchTokenizer.terms(raw.substring(index + 1, closing));
            if (!parsed.hasPhrase() && quotedTerms.size() > 0) {
                parsed.setPhraseTerms(quotedTerms);
                parsed.setHasPhrase(true);
            } else {
                extraTerms.addAll(quotedTerms);
            }
            index = closing + 1;
        }
        ArrayList<String> plainTerms = SearchTokenizer.terms(unquoted.toString());
        HashSet<String> seen = new HashSet<String>();
        addUnique(parsed.getTerms(), seen, plainTerms);
        addUnique(parsed.getTerms(), seen, extraTerms);
        return parsed;
    }

    private static void addUnique(ArrayList<String> target, HashSet<String> seen, ArrayList<String> source) {
        for (int index = 0; index < source.size(); index++) {
            String term = source.get(index);
            if (!seen.contains(term)) {
                seen.add(term);
                target.add(term);
            }
        }
    }
}
