package com.tetherolide.search;

/** A normalized term together with its character span in the original text. */
final class TokenSpan {

    private final String term;
    private final int start;
    private final int end;

    TokenSpan(String termValue, int startIndex, int endIndex) {
        this.term = termValue;
        this.start = startIndex;
        this.end = endIndex;
    }

    String getTerm() {
        return this.term;
    }

    int getStart() {
        return this.start;
    }

    int getEnd() {
        return this.end;
    }
}
