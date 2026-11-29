package com.tetherolide.mcp.http;

import java.io.IOException;

/** Resolves a named bearer token for an HTTP MCP server. */
public interface TokenSource {

    /** Returns the token for the reference, or an empty string when none is available. */
    String token(String reference) throws IOException;
}
