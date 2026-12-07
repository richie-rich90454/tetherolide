package com.tetherolide.mcp;

/** Receives server-initiated MCP notifications; params are forwarded raw. */
public interface McpNotificationListener {

    void onNotification(String method, String paramsJson);
}
