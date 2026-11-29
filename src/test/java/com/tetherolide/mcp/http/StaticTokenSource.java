package com.tetherolide.mcp.http;

/** Named token source that returns a fixed secret for one reference. */
final class StaticTokenSource implements TokenSource {

    private final String value;

    StaticTokenSource(String tokenValue) {
        this.value = tokenValue;
    }

    public String token(String reference) {
        if ("auth".equals(reference)) {
            return value;
        }
        return "";
    }
}
