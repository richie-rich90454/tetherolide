package com.tetherolide.search;

import java.util.ArrayList;
import java.util.HashSet;

/** Query text split into ordinary terms and an optional ordered phrase. */
final class ParsedQuery {

    private final ArrayList<String> terms;
    private ArrayList<String> phraseTerms;
    private boolean hasPhrase;
    private boolean allTermsRequired;

    ParsedQuery() {
        this.terms = new ArrayList<String>();
        this.phraseTerms = new ArrayList<String>();
        this.hasPhrase = false;
        this.allTermsRequired = true;
    }

    ArrayList<String> getTerms() {
        return this.terms;
    }

    ArrayList<String> getPhraseTerms() {
        return this.phraseTerms;
    }

    void setPhraseTerms(ArrayList<String> value) {
        this.phraseTerms = value;
    }

    boolean hasPhrase() {
        return this.hasPhrase;
    }

    void setHasPhrase(boolean value) {
        this.hasPhrase = value;
    }

    boolean isAllTermsRequired() {
        return this.allTermsRequired;
    }

    void setAllTermsRequired(boolean value) {
        this.allTermsRequired = value;
    }

    boolean isEmpty() {
        return this.terms.size() == 0 && !this.hasPhrase;
    }

    ArrayList<String> allTerms() {
        ArrayList<String> combined = new ArrayList<String>();
        HashSet<String> seen = new HashSet<String>();
        this.addUnique(combined, seen, this.terms);
        this.addUnique(combined, seen, this.phraseTerms);
        return combined;
    }

    private void addUnique(ArrayList<String> target, HashSet<String> seen, ArrayList<String> source) {
        for (int index = 0; index < source.size(); index++) {
            String term = source.get(index);
            if (!seen.contains(term)) {
                seen.add(term);
                target.add(term);
            }
        }
    }
}
