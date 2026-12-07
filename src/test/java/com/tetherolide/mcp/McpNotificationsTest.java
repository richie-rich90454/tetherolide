package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Server-initiated notifications update the discovered lists and keep raw payloads. */
public final class McpNotificationsTest {

    @TempDir
    Path tempDir;

    @Test
    public void listChangedRefreshesToolsAndRawPayloadIsKept() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            McpClient client = (McpClient) manager.clients().get(0);
            client.request("test/emit_notification", "{}", 5);
            manager.refreshDiscovery("fixture");

            Assertions.assertNotNull(registry.find("mcp_echo2"),
                "tools/list_changed must re-register tools");
            McpServerStatus status = manager.serverStatus("fixture");
            Assertions.assertTrue(
                status.getLastNotification().contains("notifications/tools/list_changed"),
                status.getLastNotification());

            client.request("test/emit_resources", "{}", 5);
            manager.refreshDiscovery("fixture");
            status = manager.serverStatus("fixture");
            Assertions.assertEquals(3, status.getResources().size(),
                "resources/list_changed must re-list resources");

            client.request("test/emit_prompts", "{}", 5);
            manager.refreshDiscovery("fixture");
            status = manager.serverStatus("fixture");
            Assertions.assertEquals(2, status.getPrompts().size(),
                "prompts/list_changed must re-list prompts");

            client.request("test/emit_progress", "{}", 5);
            status = manager.serverStatus("fixture");
            Assertions.assertTrue(
                status.getLastNotification().contains("notifications/progress"),
                status.getLastNotification());
            Assertions.assertTrue(status.getLastNotification().contains("\"progress\":1"),
                status.getLastNotification());
        } finally {
            manager.stop();
        }
    }
}
