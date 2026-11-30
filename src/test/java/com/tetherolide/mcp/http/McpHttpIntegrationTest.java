package com.tetherolide.mcp.http;

import com.tetherolide.mcp.HttpMcpToolAdapter;
import com.tetherolide.mcp.McpConnection;
import com.tetherolide.mcp.McpJson;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpToolInfo;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.security.EncryptedCredentialStore;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests HTTP/SSE transport wiring through the manager against a loopback fixture. */
public class McpHttpIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    public void parsesHttpTransportFields() {
        List<McpServerConfig> configs = McpJson.parseConfigs(
            httpConfig("http://127.0.0.1:9/mcp", true, "auth"));
        Assertions.assertEquals(1, configs.size());
        McpServerConfig config = configs.get(0);
        Assertions.assertEquals("http", config.getTransport());
        Assertions.assertEquals("http://127.0.0.1:9/mcp", config.getEndpoint());
        Assertions.assertEquals("auth", config.getTokenReference());
        Assertions.assertEquals("2025-06-18", config.getProtocolVersion());
        Assertions.assertEquals("stdio", new McpServerConfig().getTransport());
        McpServerConfig sse = new McpServerConfig();
        sse.setTransport("sse");
        Assertions.assertEquals("sse", sse.getTransport());
        sse.setTransport("websocket");
        Assertions.assertEquals("stdio", sse.getTransport());
    }

    @Test
    public void untrustedHttpToolsAreDenied() throws Exception {
        ManagerRpcHandler handler = new ManagerRpcHandler();
        FixtureServer server = new FixtureServer(handler);
        try {
            SimpleToolRegistry registry = new SimpleToolRegistry();
            McpManager manager = new McpManager(
                configFile(httpConfig(server.baseUrl(), false, "")), registry);
            try {
                Assertions.assertEquals(0, manager.start());
                Assertions.assertNull(registry.find("mcp_echo"));
                McpToolInfo info = new McpToolInfo();
                info.setName("echo");
                ToolResult denied = new HttpMcpToolAdapter(null, info, false).execute("{}");
                Assertions.assertFalse(denied.isOk());
                Assertions.assertTrue(denied.getError().contains("Untrusted"));
            } finally {
                manager.stop();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void trustedHttpToolIsRegisteredAndInvoked() throws Exception {
        ManagerRpcHandler handler = new ManagerRpcHandler();
        FixtureServer server = new FixtureServer(handler);
        try {
            SimpleToolRegistry registry = new SimpleToolRegistry();
            McpManager manager = new McpManager(
                configFile(httpConfig(server.baseUrl(), true, "auth")), registry);
            try {
                Assertions.assertEquals(1, manager.start());
                Tool tool = registry.find("mcp_echo");
                Assertions.assertNotNull(tool);
                // No token source is injected, so the configured reference sends no header.
                Assertions.assertEquals("", handler.authorization);
                ToolResult result = tool.execute("{\"text\":\"hi\"}");
                Assertions.assertTrue(result.isOk());
                Assertions.assertTrue(result.getOutput().contains("done"));
            } finally {
                manager.stop();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void injectedCredentialSourceResolvesBearerToken() throws Exception {
        CredentialStore store = new EncryptedCredentialStore(
            tempDir.resolve("credentials"), "test-password".toCharArray());
        store.store("auth", "secret");
        ManagerRpcHandler handler = new ManagerRpcHandler();
        FixtureServer server = new FixtureServer(handler);
        try {
            SimpleToolRegistry registry = new SimpleToolRegistry();
            McpManager manager = new McpManager(
                configFile(httpConfig(server.baseUrl(), true, "auth")),
                registry, new CredentialTokenSource(store));
            try {
                Assertions.assertEquals(1, manager.start());
                Assertions.assertEquals("Bearer secret", handler.authorization);
            } finally {
                manager.stop();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void stopClosesBothTransports() throws Exception {
        ManagerRpcHandler handler = new ManagerRpcHandler();
        FixtureServer server = new FixtureServer(handler);
        try {
            McpManager manager = new McpManager(configFile(mixedConfig(server)),
                new SimpleToolRegistry());
            Assertions.assertEquals(2, manager.start());
            Assertions.assertEquals(2, manager.clients().size());
            HttpMcpClient httpClient = null;
            for (int index = 0; index < manager.clients().size(); index++) {
                McpConnection connection = manager.clients().get(index);
                if (connection instanceof HttpMcpClient) {
                    httpClient = (HttpMcpClient) connection;
                }
            }
            Assertions.assertNotNull(httpClient);
            Assertions.assertTrue(httpClient.isConnected());
            manager.stop();
            Assertions.assertFalse(httpClient.isConnected());
            Assertions.assertEquals(0, manager.clients().size());
        } finally {
            server.stop();
        }
    }

    private String mixedConfig(FixtureServer server) {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        String stdio = "{\"id\":\"local\",\"transport\":\"stdio\",\"trusted\":true,"
            + "\"command\":" + McpJson.quote(java)
            + ",\"arguments\":" + McpJson.quote("-cp " + System.getProperty("java.class.path")
                + " com.tetherolide.mcp.TestMcpServer")
            + ",\"enabled\":true}";
        String http = "{\"id\":\"remote\",\"transport\":\"http\",\"trusted\":true,"
            + "\"endpoint\":" + McpJson.quote(server.baseUrl()) + ",\"enabled\":true}";
        return "[" + stdio + "," + http + "]";
    }

    private Path configFile(String contents) throws IOException {
        Path file = tempDir.resolve("mcp-servers.json");
        Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String httpConfig(String endpoint, boolean trusted, String tokenReference) {
        return "[{\"id\":\"remote\",\"name\":\"Remote\",\"transport\":\"http\","
            + "\"endpoint\":" + McpJson.quote(endpoint)
            + ",\"tokenReference\":" + McpJson.quote(tokenReference)
            + ",\"trusted\":" + trusted + ",\"enabled\":true}]";
    }
}
