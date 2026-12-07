package com.tetherolide.mcp.http;

import java.io.IOException;

/** A JSON-RPC error returned by a reachable server; the connection is still alive. */
public final class McpRemoteError extends IOException {

    private static final long serialVersionUID = 1L;

    public McpRemoteError(String message) {
        super(message);
    }
}
