package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A dead stdio connection is replaced once, with the tools re-registered. */
public final class McpReconnectTest {

    @TempDir
    Path tempDir;

    @Test
    public void deadConnectionIsReplacedAndTheToolStillWorks() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            McpClient first = (McpClient) manager.clients().get(0);
            first.close();

            Tool tool = registry.find("mcp_echo");
            Assertions.assertNotNull(tool);
            ToolResult result = tool.execute("{}");
            Assertions.assertTrue(result.isOk(), result.getError());

            McpServerStatus status = manager.serverStatus("fixture");
            Assertions.assertTrue(status.isConnected(), status.getLastError());
            // The dead process was removed, not accumulated.
            Assertions.assertEquals(1, manager.clients().size());
            Assertions.assertEquals("2025-06-18", status.getNegotiatedVersion());
        } finally {
            manager.stop();
        }
    }

    @Test
    public void reconnectOfAnUnknownServerReportsFailure() {
        McpManager manager = new McpManager(tempDir.resolve("missing.json"),
            new SimpleToolRegistry());
        try {
            Assertions.assertFalse(manager.reconnect("missing"));
        } finally {
            manager.stop();
        }
    }
}
