package com.tetherolide.mcp.http;

/** Named token source that never supplies a credential. */
public final class EmptyTokenSource implements TokenSource {

    public String token(String reference) {
        return "";
    }
}
