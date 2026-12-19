package com.tetherolide.plugin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Runtime tools/list discovery merged with capabilities from a trusted manifest. */
public final class PluginDiscoveryTest {

    @Test
    public void discoveredNamesMergeWithDeclaredToolCapabilities() throws Exception {
        DiscoveryHandler handler = new DiscoveryHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-plugin-discovery-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            String base = PluginTestSupport.manifestJson("remote", true,
                PluginTestSupport.executable(), "entry.bin", hash,
                "[\"tool:echo\"]", "[\"tool:echo\"]");
            String manifest = base.substring(0, base.length() - 1)
                + ",\"transport\":\"http\",\"endpoint\":" + PluginJson.quote(endpoint) + "}";
            PluginTestSupport.write(directory, "remote.json",
                PluginTestSupport.signed(manifest));

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);

            Assertions.assertTrue(handler.methods.contains("tools/list"));
            PluginDescriptor descriptor = registry.getDescriptor("remote");
            Assertions.assertEquals(2, descriptor.getToolNames().size());
            Assertions.assertTrue(descriptor.getToolNames().contains("echo"));
            Assertions.assertTrue(descriptor.getToolNames().contains("search"));
            Assertions.assertNotNull(tools.find("plugin_remote_echo"));
            Tool discovered = tools.find("plugin_remote_search");
            Assertions.assertNotNull(discovered);
            ToolResult result = discovered.execute("{}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(result.getOutput().contains("called:search"),
                result.getOutput());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void untrustedPluginNeverRunsToolsListOrExposesTools() throws Exception {
        DiscoveryHandler handler = new DiscoveryHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-plugin-untrusted-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            String base = PluginTestSupport.manifestJson("remote", false,
                PluginTestSupport.executable(), "entry.bin", hash,
                "[\"tool:echo\"]", "[\"tool:echo\"]");
            String manifest = base.substring(0, base.length() - 1)
                + ",\"transport\":\"http\",\"endpoint\":" + PluginJson.quote(endpoint) + "}";
            PluginTestSupport.write(directory, "remote.json", manifest);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);

            Assertions.assertTrue(handler.methods.isEmpty());
            Assertions.assertNull(tools.find("plugin_remote_echo"));
            Assertions.assertNull(tools.find("plugin_remote_search"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    /** Named handler that answers initialize, tools/list and tools/call. */
    private static final class DiscoveryHandler implements HttpHandler {

        final ArrayList<String> methods = new ArrayList<String>();

        public void handle(HttpExchange exchange) throws IOException {
            String body = read(exchange);
            String id = PluginJson.field(body, "id");
            String method = PluginJson.field(body, "method");
            synchronized (methods) {
                methods.add(method);
            }
            String result;
            if ("initialize".equals(method)) {
                result = "{\"protocolVersion\":\"1\"}";
            } else if ("tools/list".equals(method)) {
                result = "{\"tools\":[{\"name\":\"search\"},{\"name\":\"echo\"}]}";
            } else {
                String parameters = PluginJson.extractRaw(body, "params");
                String name = PluginJson.field(parameters, "name");
                result = "{\"output\":" + PluginJson.quote("called:" + name) + "}";
            }
            String reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":" + result + "}";
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            OutputStream stream = exchange.getResponseBody();
            try {
                stream.write(bytes);
            } finally {
                stream.close();
            }
            exchange.close();
        }

        private static String read(HttpExchange exchange) throws IOException {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            while (true) {
                int count = exchange.getRequestBody().read(chunk);
                if (count < 0) {
                    break;
                }
                buffer.write(chunk, 0, count);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
