package com.tetherolide.plugin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.mcp.http.TokenSource;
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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Trust gating, integrity rejection, handshake, registration and lifecycle. */
public class PluginRegistryTest {

    @Test
    public void onlyTrustedIntactPluginsAreRegisteredAndStarted() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(), hash,
                    "[\"tool:echo\"]", "[\"tool:echo\"]")));
            PluginTestSupport.write(directory, "untrusted.json",
                PluginTestSupport.manifestJson("untrusted", false,
                    "C:\\definitely\\missing\\plugin.exe", "entry.bin", hash, "[]", "[]"));

            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(2, registry.getDescriptors().size());
            Assertions.assertTrue(registry.isRegistered("trusted"));
            Assertions.assertFalse(registry.isRegistered("untrusted"));
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED,
                registry.getDescriptor("untrusted").getStatus());

            try {
                registry.start("untrusted");
                Assertions.fail("an untrusted plugin must never start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("untrusted"), error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("untrusted"));

            PluginProcess process = registry.start("trusted");
            Assertions.assertNotNull(process);
            Assertions.assertTrue(process.isRunning());
            Assertions.assertEquals(process, registry.start("trusted"));
            Assertions.assertTrue(registry.stop("trusted"));
            Assertions.assertTrue(process.waitFor(5L));
            Assertions.assertEquals(0, process.getExitCode());
            Assertions.assertFalse(registry.stop("trusted"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void integrityMismatchDeniesStartWithoutExecuting() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            PluginTestSupport.write(directory, "entry.bin", "fixture");
            PluginTestSupport.write(directory, "tampered.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("tampered", true,
                    "C:\\missing\\plugin.exe", "entry.bin", PluginTestSupport.zeroHash(),
                    "[]", "[]")));
            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                registry.getDescriptor("tampered").getStatus());
            try {
                registry.start("tampered");
                Assertions.fail("a tampered plugin must never start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("integrity"), error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("tampered"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void entrypointOutsidePluginDirectoryIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            PluginTestSupport.write(directory, "escape.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("escape", true,
                    PluginTestSupport.executable(), "../outside.bin",
                    PluginTestSupport.zeroHash(), "[]", "[]")));
            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                registry.getDescriptor("escape").getStatus());
            Assertions.assertTrue(registry.getDescriptor("escape").getReason().contains("escapes"),
                registry.getDescriptor("escape").getReason());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void entrypointSymlinkEscapingPluginDirectoryIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-symlink-");
        Path outside = Files.createTempDirectory("tetherolide-outside-");
        try {
            Path outsideFile = PluginTestSupport.write(outside, "outside.bin", "outside payload");
            Path link = directory.resolve("escape.bin");
            try {
                Files.createSymbolicLink(link, outsideFile.toAbsolutePath());
            } catch (IOException error) {
                Assumptions.assumeTrue(false, "symlinks are unavailable on this platform");
            } catch (UnsupportedOperationException error) {
                Assumptions.assumeTrue(false, "symlinks are unavailable on this platform");
            }
            PluginTestSupport.write(directory, "escape.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("escape", true,
                    PluginTestSupport.executable(), "escape.bin",
                    PluginIntegrity.sha256(outsideFile), "[]", "[]")));
            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                registry.getDescriptor("escape").getStatus());
            Assertions.assertTrue(registry.getDescriptor("escape").getReason().contains("escapes"),
                registry.getDescriptor("escape").getReason());
            Assertions.assertNull(registry.getProcess("escape"));
        } finally {
            PluginTestSupport.deleteTree(directory);
            PluginTestSupport.deleteTree(outside);
        }
    }

    @Test
    public void registerToolsExposesTrustedToolThroughToolRegistry() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-tools-");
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

            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Tool tool = tools.find("plugin_trusted_echo");
            Assertions.assertNotNull(tool);
            ToolResult result = tool.execute("{\"text\":\"ping\"}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(result.getOutput().contains("ping"), result.getOutput());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void registerToolsSkipsUntrustedAndIntegrityFailedPlugins() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-skip-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "untrusted.json",
                PluginTestSupport.manifestJson("untrusted", false, PluginTestSupport.executable(),
                    "entry.bin", hash, "[\"tool:echo\"]", "[\"tool:echo\"]"));
            PluginTestSupport.write(directory, "tampered.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("tampered", true,
                    PluginTestSupport.executable(), "entry.bin", PluginTestSupport.zeroHash(),
                    "[\"tool:echo\"]", "[\"tool:echo\"]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();

            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNull(tools.find("plugin_untrusted_echo"));
            Assertions.assertNull(tools.find("plugin_tampered_echo"));
            Assertions.assertNull(registry.getProcess("untrusted"));
            Assertions.assertNull(registry.getProcess("tampered"));
            Assertions.assertEquals(0, tools.all().size());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void stopAllStopsRegisteredPluginProcesses() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-stop-");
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

            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            PluginProcess process = registry.getProcess("trusted");
            Assertions.assertNotNull(process);
            Assertions.assertTrue(process.isRunning());
            registry.stopAll();
            Assertions.assertFalse(process.isRunning());
            Assertions.assertTrue(process.waitFor(5L));
            Assertions.assertEquals(0, process.getExitCode());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void httpPluginToolIsRegisteredAndCalledOverTransport() throws Exception {
        RpcHandler handler = new RpcHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-registry-http-");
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
            Tool tool = tools.find("plugin_remote_echo");
            Assertions.assertNotNull(tool);
            ToolResult result = tool.execute("{\"text\":\"ping\"}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(result.getOutput().contains("ping"), result.getOutput());
            Assertions.assertTrue(handler.methods.contains("initialize"));
            Assertions.assertTrue(handler.methods.contains("tools/call"));
            Assertions.assertNull(registry.getProcess("remote"));

            registry.stopAll();
            ToolResult afterStop = tool.execute("{\"text\":\"ping\"}");
            Assertions.assertFalse(afterStop.isOk());
            Assertions.assertTrue(afterStop.getError().contains("not connected"),
                afterStop.getError());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void tokenReferenceIsPassedToHttpTransport() throws Exception {
        RpcHandler handler = new RpcHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-registry-token-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            String base = PluginTestSupport.manifestJson("remote", true,
                PluginTestSupport.executable(), "entry.bin", hash,
                "[\"tool:echo\"]", "[\"tool:echo\"]");
            String manifest = base.substring(0, base.length() - 1)
                + ",\"transport\":\"http\",\"endpoint\":" + PluginJson.quote(endpoint)
                + ",\"tokenReference\":\"plugin/main\"}";
            PluginTestSupport.write(directory, "remote.json",
                PluginTestSupport.signed(manifest));

            RecordingTokenSource source = new RecordingTokenSource();
            registry = PluginTestSupport.registry(directory);
            registry.setTokenSource(source);
            registry.loadDirectory();
            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Tool tool = tools.find("plugin_remote_echo");
            Assertions.assertNotNull(tool);
            ToolResult result = tool.execute("{\"text\":\"ping\"}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(source.references.contains("plugin/main"),
                "the manifest's named reference must reach the token source");
            Assertions.assertTrue(handler.authorizations.contains("Bearer secret"),
                "the named token must be sent to the plugin endpoint");
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void untrustedManifestWithTokenReferenceNeverConnects() throws Exception {
        RpcHandler handler = new RpcHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/plugin", handler);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        Path directory = Files.createTempDirectory("tetherolide-registry-untrusted-token-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            String base = PluginTestSupport.manifestJson("remote", false,
                PluginTestSupport.executable(), "entry.bin", hash,
                "[\"tool:echo\"]", "[\"tool:echo\"]");
            String manifest = base.substring(0, base.length() - 1)
                + ",\"transport\":\"http\",\"endpoint\":" + PluginJson.quote(endpoint)
                + ",\"tokenReference\":\"plugin/main\"}";
            PluginTestSupport.write(directory, "remote.json", manifest);

            RecordingTokenSource source = new RecordingTokenSource();
            registry = PluginTestSupport.registry(directory);
            registry.setTokenSource(source);
            registry.loadDirectory();
            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertNull(tools.find("plugin_remote_echo"));
            Assertions.assertTrue(handler.methods.isEmpty());
            Assertions.assertTrue(source.references.isEmpty());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            server.stop(0);
            PluginTestSupport.deleteTree(directory);
        }
    }

    /** Named token source that records the reference it was asked to resolve. */
    private static final class RecordingTokenSource implements TokenSource {

        final ArrayList<String> references = new ArrayList<String>();

        public String token(String reference) throws IOException {
            synchronized (references) {
                references.add(reference);
            }
            return "secret";
        }
    }

    /** Named handler that answers initialize and tools/call with the matching id. */
    private static final class RpcHandler implements HttpHandler {

        final ArrayList<String> methods = new ArrayList<String>();
        final ArrayList<String> authorizations = new ArrayList<String>();

        public void handle(HttpExchange exchange) throws IOException {
            String body = read(exchange);
            String id = PluginJson.field(body, "id");
            String method = PluginJson.field(body, "method");
            synchronized (methods) {
                methods.add(method);
            }
            synchronized (authorizations) {
                authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            }
            String result;
            if ("initialize".equals(method)) {
                result = "{\"protocolVersion\":\"1\"}";
            } else {
                String parameters = PluginJson.extractRaw(body, "params");
                String arguments = PluginJson.extractRaw(parameters, "arguments");
                result = "{\"output\":" + PluginJson.quote(arguments) + "}";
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
