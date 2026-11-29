package com.tetherolide.plugin.transports;

import com.tetherolide.mcp.http.TokenSource;

/** Named token source that always returns one fixed secret for any reference. */
final class FixedTokenSource implements TokenSource {

    private final String token;

    FixedTokenSource(String value) {
        this.token = value;
    }

    public String token(String reference) {
        return token;
    }
}
