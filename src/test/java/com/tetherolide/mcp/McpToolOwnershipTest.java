package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** MCP tools are owned by their server and removed with it, then restored on reconnect. */
public final class McpToolOwnershipTest {

    @TempDir
    Path tempDir;

    @Test
    public void removingAServerUnregistersItsTools() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            Assertions.assertNotNull(registry.find("mcp_echo"));

            Assertions.assertTrue(manager.remove("fixture"));
            Assertions.assertNull(registry.find("mcp_echo"));
            Assertions.assertTrue(registry.all().isEmpty());
        } finally {
            manager.stop();
        }
    }

    @Test
    public void reconnectRestoresTheToolsItDropped() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            Assertions.assertNotNull(registry.find("mcp_echo"));
            McpClient first = (McpClient) manager.clients().get(0);
            first.close();

            Assertions.assertTrue(manager.reconnect("fixture"));
            Assertions.assertNotNull(registry.find("mcp_echo"));
            Assertions.assertTrue(manager.serverStatus("fixture").isConnected());
        } finally {
            manager.stop();
        }
    }

    @Test
    public void stoppingTheManagerUnregistersEverything() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        Assertions.assertEquals(1, manager.start());
        Assertions.assertNotNull(registry.find("mcp_echo"));
        manager.stop();
        Assertions.assertNull(registry.find("mcp_echo"));
        Assertions.assertTrue(registry.all().isEmpty());
    }
}
