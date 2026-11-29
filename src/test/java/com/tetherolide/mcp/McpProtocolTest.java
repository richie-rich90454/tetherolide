package com.tetherolide.mcp;

import com.tetherolide.tool.ToolResult;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** End-to-end MCP handshake, discovery, and tool invocation over stdio. */
public class McpProtocolTest {

    @Test
    public void connectsDiscoversAndCallsATool() throws Exception {
        McpServerConfig config = new McpServerConfig();
        config.setId("fixture");
        config.setTrusted(true);
        config.setCommand(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
        config.setArguments("-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.mcp.TestMcpServer");
        McpClient client = new McpClient(config);
        client.connect();
        try {
            Assertions.assertTrue(client.isConnected());
            String tools = client.request("tools/list", "{}", 10);
            Assertions.assertTrue(tools.contains("echo"));
            McpToolInfo info = new McpToolInfo();
            info.setName("echo");
            ToolResult result = new McpToolAdapter(client, info, true).execute("{}");
            Assertions.assertTrue(result.isOk());
            Assertions.assertTrue(result.getOutput().contains("ok"));
        } finally {
            client.close();
        }
    }
}
