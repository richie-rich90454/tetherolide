package com.tetherolide.plugin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.tool.SimpleToolRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tools belong to the plugin that registered them and leave with it. */
public final class PluginToolOwnershipTest {

    @Test
    public void stoppingAStdioPluginUnregistersItsTools() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-owner-stdio-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(), hash,
                    "[\"tool:echo\"]", "[\"tool:echo\"]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            SimpleToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNotNull(tools.find("plugin_trusted_echo"));
            Assertions.assertTrue(registry.isRunning("trusted"));

            Assertions.assertTrue(registry.stop("trusted"));
            Assertions.assertNull(tools.find("plugin_trusted_echo"));
            Assertions.assertFalse(registry.isRunning("trusted"));
            Assertions.assertFalse(registry.stop("trusted"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void remotePluginStopIsVisibleAndUnregistersItsTools() throws Exception {
        RpcHandler handler = new RpcHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-owner-remote-");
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
            SimpleToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNotNull(tools.find("plugin_remote_echo"));
            // A remote plugin has no child process, only a transport.
            Assertions.assertNull(registry.getProcess("remote"));
            Assertions.assertTrue(registry.isRunning("remote"));

            Assertions.assertTrue(registry.stop("remote"));
            Assertions.assertNull(tools.find("plugin_remote_echo"));
            Assertions.assertFalse(registry.isRunning("remote"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void rescanReplacesOldToolsInsteadOfLeavingStaleOnes() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-owner-rescan-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(), hash,
                    "[\"tool:echo\"]", "[\"tool:echo\"]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            SimpleToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNotNull(tools.find("plugin_trusted_echo"));

            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(), hash,
                    "[\"tool:other\"]", "[\"tool:other\"]")));
            registry.refresh(tools);
            Assertions.assertNull(tools.find("plugin_trusted_echo"));
            Assertions.assertNotNull(tools.find("plugin_trusted_other"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void deadProcessToolsAreDropped() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-owner-dead-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(), hash,
                    "[\"tool:echo\"]", "[\"tool:echo\"]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            SimpleToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNotNull(tools.find("plugin_trusted_echo"));

            registry.getProcess("trusted").close();
            Assertions.assertFalse(registry.isRunning("trusted"));
            Assertions.assertTrue(registry.unregisterDeadTools() > 0);
            Assertions.assertNull(tools.find("plugin_trusted_echo"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    /** Answers initialize and tools/list so a remote plugin can register one tool. */
    private static final class RpcHandler implements HttpHandler {

        public void handle(HttpExchange exchange) throws IOException {
            String body = read(exchange);
            String id = PluginJson.field(body, "id");
            String method = PluginJson.field(body, "method");
            String result;
            if ("initialize".equals(method)) {
                result = "{\"protocolVersion\":\"1\"}";
            } else if ("tools/list".equals(method)) {
                result = "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\"}]}";
            } else {
                result = "{\"output\":\"ok\"}";
            }
            String response = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":" + result + "}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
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
