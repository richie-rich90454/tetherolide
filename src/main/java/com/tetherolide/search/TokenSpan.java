package com.tetherolide.search;

/** A normalized term together with its character span in the original text. */
public final class TokenSpan {

    private final String term;
    private final int start;
    private final int end;

    public TokenSpan(String termValue, int startIndex, int endIndex) {
        this.term = termValue;
        this.start = startIndex;
        this.end = endIndex;
    }

    public String getTerm() {
        return this.term;
    }

    public int getStart() {
        return this.start;
    }

    public int getEnd() {
        return this.end;
    }
}
