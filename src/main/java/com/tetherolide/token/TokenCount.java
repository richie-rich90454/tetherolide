package com.tetherolide.token;

/** A token count that states whether it is exact or estimated. */
public class TokenCount {

    private final long count;
    private final boolean exact;

    public TokenCount(long value, boolean isExact) {
        this.count = value;
        this.exact = isExact;
    }

    public long getCount() {
        return count;
    }

    public boolean isExact() {
        return exact;
    }
}
