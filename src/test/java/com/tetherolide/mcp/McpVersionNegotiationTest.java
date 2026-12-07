package com.tetherolide.mcp;

import com.tetherolide.mcp.http.FixtureServer;
import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.mcp.http.HttpMcpConfig;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The supported revision is sent, the server's choice is recorded per connection. */
public final class McpVersionNegotiationTest {

    @Test
    public void stdioRecordsAnOlderServerRevision() throws Exception {
        McpClient client = new McpClient(McpTestSupport.stdioConfig("fixture", "old-version"));
        client.connect();
        try {
            Assertions.assertEquals("2024-11-05", client.getNegotiatedVersion());
        } finally {
            client.close();
        }
    }

    @Test
    public void stdioSendsOurSupportedRevision() throws Exception {
        McpClient client = new McpClient(McpTestSupport.stdioConfig("fixture", "echo-version"));
        client.connect();
        try {
            Assertions.assertEquals(new McpServerConfig().getProtocolVersion(),
                client.getNegotiatedVersion());
        } finally {
            client.close();
        }
    }

    @Test
    public void httpUsesTheNegotiatedRevisionAfterInitialize() throws Exception {
        FixtureServer.McpHandler handler = new FixtureServer.McpHandler();
        FixtureServer server = new FixtureServer(handler);
        HttpMcpConfig config = new HttpMcpConfig();
        config.setEndpoint(server.baseUrl());
        HttpMcpClient client = new HttpMcpClient(config);
        try {
            client.connect();
            client.initialize();
            Assertions.assertEquals("2025-06-18", handler.firstProtocolVersion);
            Assertions.assertEquals("2024-11-05", client.getNegotiatedVersion());
            client.listTools();
            Assertions.assertEquals("2024-11-05", handler.lastProtocolVersion);
        } finally {
            client.close();
            server.stop();
        }
    }
}
