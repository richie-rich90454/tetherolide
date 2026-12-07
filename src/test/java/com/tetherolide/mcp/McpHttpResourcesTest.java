package com.tetherolide.mcp;

import com.tetherolide.mcp.http.FixtureServer;
import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** HTTP transport covers resources, prompts, version recording and reconnect. */
public final class McpHttpResourcesTest {

    @TempDir
    Path tempDir;

    @Test
    public void discoversResourcesAndPromptsOverHttp() throws Exception {
        FixtureServer.McpHandler handler = new FixtureServer.McpHandler();
        FixtureServer server = new FixtureServer(handler);
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir,
                McpTestSupport.httpConfig("remote", server.baseUrl())),
            new SimpleToolRegistry());
        try {
            Assertions.assertEquals(1, manager.start());
            McpServerStatus status = manager.serverStatus("remote");
            Assertions.assertNotNull(status);
            Assertions.assertTrue(status.isConnected(), status.getLastError());
            Assertions.assertEquals("2024-11-05", status.getNegotiatedVersion());
            Assertions.assertEquals(1, status.getResources().size());
            Assertions.assertEquals(1, status.getPrompts().size());
            Assertions.assertTrue(
                manager.readResource("remote", "file:///http.txt").contains("http-body"));
            Assertions.assertTrue(manager.runPrompt("remote", "summarize", "{}").contains("hi"));
        } finally {
            manager.stop();
            server.stop();
        }
    }

    @Test
    public void closedHttpConnectionIsReplacedOnce() throws Exception {
        FixtureServer.McpHandler handler = new FixtureServer.McpHandler();
        FixtureServer server = new FixtureServer(handler);
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir,
                McpTestSupport.httpConfig("remote", server.baseUrl())),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            HttpMcpClient first = (HttpMcpClient) manager.clients().get(0);
            first.close();

            Tool tool = registry.find("mcp_echo");
            Assertions.assertNotNull(tool);
            ToolResult result = tool.execute("{}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(manager.serverStatus("remote").isConnected());
            Assertions.assertEquals(1, manager.clients().size());
        } finally {
            manager.stop();
            server.stop();
        }
    }
}
