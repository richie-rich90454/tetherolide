package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * MCP disconnect recovery: an in-flight call fails clearly when the server dies,
 * and a reconnect re-registers tools while refreshing resources and prompts.
 */
@Timeout(120)
public final class McpDisconnectRecoveryTest {

    @TempDir
    Path tempDir;

    @Test
    public void inFlightCallFailsClearlyWhenTheServerDies() throws Exception {
        McpClient client = new McpClient(crashingConfig());
        try {
            client.connect();
            Assertions.assertTrue(client.isConnected());
            Assertions.assertEquals("2025-06-18", client.getNegotiatedVersion());

            IOException inFlight = Assertions.assertThrows(IOException.class, new CrashCall(client));
            Assertions.assertTrue(inFlight.getMessage().contains("MCP request failed"),
                inFlight.getMessage());
            Assertions.assertTrue(inFlight.getMessage().contains("closed the connection"),
                inFlight.getMessage());
            Assertions.assertFalse(client.isConnected());
            Assertions.assertTrue(client.getLastError().contains("closed the connection"),
                client.getLastError());

            IOException later = Assertions.assertThrows(IOException.class, new PlainCall(client));
            Assertions.assertTrue(later.getMessage().contains("not connected"), later.getMessage());
        } finally {
            client.close();
        }
    }

    @Test
    public void reconnectReRegistersToolsAndRefreshesResourcesAndPrompts() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            McpServerStatus initial = manager.serverStatus("fixture");
            Assertions.assertNotNull(initial);
            Assertions.assertEquals(2, initial.getResources().size());
            Assertions.assertEquals(1, initial.getPrompts().size());
            Assertions.assertNotNull(registry.find("mcp_echo"));

            McpClient client = (McpClient) manager.clients().get(0);
            client.request("test/emit_resources", "{}", 10);
            client.request("test/emit_prompts", "{}", 10);
            manager.refreshDiscovery("fixture");
            Assertions.assertEquals(3, manager.serverStatus("fixture").getResources().size());
            Assertions.assertEquals(2, manager.serverStatus("fixture").getPrompts().size());

            // Lose the connection, then recover it through the bounded reconnect path.
            client.close();
            Assertions.assertTrue(manager.reconnect("fixture"));
            McpServerStatus recovered = manager.serverStatus("fixture");
            Assertions.assertTrue(recovered.isConnected(), recovered.getLastError());
            Assertions.assertNotNull(registry.find("mcp_echo"));
            Assertions.assertTrue(registry.find("mcp_echo").execute("{}").isOk());

            // A fresh server session only exposes its initial resources and prompts,
            // so these counts prove the lists were refreshed after the reconnect.
            Assertions.assertEquals(2, recovered.getResources().size());
            Assertions.assertEquals(1, recovered.getPrompts().size());
            Assertions.assertTrue(manager.readResource("fixture", "file:///a.txt")
                .contains("body:file:///a.txt"));
        } finally {
            manager.stop();
        }
    }

    private McpServerConfig crashingConfig() {
        McpServerConfig config = new McpServerConfig();
        config.setId("crash");
        config.setName("crash");
        config.setTrusted(true);
        config.setCommand(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
        config.setArguments("-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.mcp.CrashingMcpServer");
        return config;
    }

    private static final class CrashCall implements Executable {

        private final McpClient client;

        CrashCall(McpClient value) {
            this.client = value;
        }

        public void execute() throws IOException {
            this.client.request("test/crash", "{}", 30);
        }
    }

    private static final class PlainCall implements Executable {

        private final McpClient client;

        PlainCall(McpClient value) {
            this.client = value;
        }

        public void execute() throws IOException {
            this.client.request("tools/list", "{}", 5);
        }
    }
}
