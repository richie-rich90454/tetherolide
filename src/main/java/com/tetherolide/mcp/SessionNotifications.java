package com.tetherolide.mcp;

/** Routes MCP notifications from one server session to its handler. */
final class SessionNotifications implements McpNotificationListener {

    private final McpServerSession server;

    SessionNotifications(McpServerSession value) {
        this.server = value;
    }

    public void onNotification(String method, String paramsJson) {
        server.handleNotification(method, paramsJson);
    }
}
