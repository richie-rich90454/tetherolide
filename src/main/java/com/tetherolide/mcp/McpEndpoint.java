package com.tetherolide.mcp;

import java.io.IOException;

/** A live MCP transport that can carry JSON-RPC requests. */
public interface McpEndpoint extends McpConnection {

    String request(String method, String paramsJson, int timeoutSeconds) throws IOException;

    boolean isConnected();

    String getNegotiatedVersion();

    String getCapabilitiesJson();
}
