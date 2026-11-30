package com.tetherolide.plugin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.plugin.transports.HttpPluginTransport;
import com.tetherolide.tool.ToolResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Native tool contract mapping with declared-permission enforcement. */
public class PluginToolAdapterTest {

    @Test
    public void declaredToolCanBeInvoked() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-adapter-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[\"tool:echo\"]", true);
            PluginToolAdapter adapter = new PluginToolAdapter(manifest, process, "echo");
            Assertions.assertEquals("plugin_fixture_echo", adapter.name());
            Assertions.assertTrue(adapter.description().contains("echo"));
            Assertions.assertTrue(adapter.inputSchemaJson().contains("object"));
            ToolResult result = adapter.execute("{\"text\":\"ping\"}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(result.getOutput().contains("ping"), result.getOutput());
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void httpTransportToolIsInvokedOverJsonRpc() throws Exception {
        EchoHandler handler = new EchoHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        try {
            HttpPluginTransport transport = new HttpPluginTransport(endpoint);
            try {
                transport.connect();
                PluginToolAdapter adapter = new PluginToolAdapter(
                    httpManifest(endpoint), transport, "echo");
                ToolResult result = adapter.execute("{\"text\":\"ping\"}");
                Assertions.assertTrue(result.isOk(), result.getError());
                Assertions.assertTrue(result.getOutput().contains("ping"), result.getOutput());
                Assertions.assertTrue(handler.lastBody.contains("\"method\":\"tools/call\""));
            } finally {
                transport.close();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void httpTransportDeniesUntrustedPluginBeforeUse() throws Exception {
        HttpPluginTransport transport = new HttpPluginTransport("http://127.0.0.1:1/plugin");
        PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[\"tool:echo\"]", false);
        PluginToolAdapter adapter = new PluginToolAdapter(manifest, transport, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("Untrusted"), result.getError());
        Assertions.assertFalse(transport.isConnected());
        transport.close();
    }

    @Test
    public void missingPermissionDeniesWithoutContactingProcess() throws Exception {
        PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[]", true);
        PluginToolAdapter adapter = new PluginToolAdapter(
            manifest, (PluginProcess) null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("permission"), result.getError());
    }

    @Test
    public void untrustedPluginDeniesWithoutContactingProcess() throws Exception {
        PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[\"tool:echo\"]", false);
        PluginToolAdapter adapter = new PluginToolAdapter(
            manifest, (PluginProcess) null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("Untrusted"), result.getError());
    }

    @Test
    public void undeclaredCapabilityIsDenied() throws Exception {
        PluginManifest manifest = manifestWith("[]", "[\"tool:echo\"]", true);
        PluginToolAdapter adapter = new PluginToolAdapter(
            manifest, (PluginProcess) null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("does not declare tool"), result.getError());
    }

    private static PluginManifest manifestWith(String capabilities, String permissions,
            boolean trusted) throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", trusted,
            PluginTestSupport.executable(), "entry.bin", PluginTestSupport.zeroHash(),
            capabilities, permissions);
        return PluginManifest.parse(json);
    }

    private static PluginManifest httpManifest(String endpoint) throws Exception {
        String base = PluginTestSupport.manifestJson("fixture", true,
            PluginTestSupport.executable(), "entry.bin", PluginTestSupport.zeroHash(),
            "[\"tool:echo\"]", "[\"tool:echo\"]");
        String withTransport = base.substring(0, base.length() - 1)
            + ",\"transport\":\"http\",\"endpoint\":" + PluginJson.quote(endpoint) + "}";
        return PluginManifest.parse(withTransport);
    }

    /** Named handler that echoes the tool arguments as one JSON-RPC result. */
    private static final class EchoHandler implements HttpHandler {

        volatile String lastBody = "";

        public void handle(HttpExchange exchange) throws IOException {
            lastBody = read(exchange);
            String output = "{\"text\":\"ping\"}";
            String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":"
                + "{\"output\":" + PluginJson.quote(output) + "}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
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
