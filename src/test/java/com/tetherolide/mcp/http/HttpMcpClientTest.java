package com.tetherolide.mcp.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.tetherolide.mcp.McpJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests the HTTP/SSE MCP transport against a loopback HttpServer fixture. */
public class HttpMcpClientTest {

    @Test
    public void initializeHandshakePostsHeadersAndNotification() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,"
            + "\"result\":{\"protocolVersion\":\"2025-06-18\"}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                String reply = client.initialize();
                Assertions.assertTrue(reply.contains("2025-06-18"));
                Assertions.assertTrue(handler.firstRequestBody.contains("\"method\":\"initialize\""));
                Assertions.assertTrue(handler.firstRequestBody.contains("Tetherolide"));
                Assertions.assertTrue(handler.lastRequestBody.contains("notifications/initialized"));
                Assertions.assertEquals("2025-06-18", handler.protocolVersion);
                Assertions.assertEquals(2, handler.requestCount);
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void parsesToolsListResult() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"tools\":["
            + "{\"name\":\"echo\",\"description\":\"Echo tool\"}]}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                String reply = client.listTools();
                Assertions.assertTrue(reply.contains("\"name\":\"echo\""));
                Assertions.assertTrue(reply.contains("Echo tool"));
                Assertions.assertTrue(handler.lastRequestBody.contains("\"method\":\"tools/list\""));
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void postsToolCallArgumentsAndReturnsResult() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,"
            + "\"result\":{\"content\":[{\"text\":\"done\"}]}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                String reply = client.callTool("echo", "{\"text\":\"hi\"}");
                Assertions.assertTrue(reply.contains("done"));
                Assertions.assertTrue(handler.lastRequestBody.contains("\"name\":\"echo\""));
                Assertions.assertTrue(handler.lastRequestBody.contains("\"text\":\"hi\""));
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void parsesJsonRpcEventFromSseStream() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.contentType = "text/event-stream";
        handler.responseBody = ": ping\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,"
            + "\"result\":{\"ok\":true}}\n\n";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                String reply = client.listTools();
                Assertions.assertTrue(reply.contains("\"ok\":true"));
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void rejectsOversizedSseLine() throws Exception {
        StringBuilder body = new StringBuilder("data: ");
        for (int index = 0; index < 300 * 1024; index++) {
            body.append('x');
        }
        body.append("\n\n");
        RpcHandler handler = new RpcHandler();
        handler.contentType = "text/event-stream";
        handler.responseBody = body.toString();
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                try {
                    client.listTools();
                    Assertions.fail("Expected an oversized SSE line to be rejected");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("256 KiB"));
                }
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void unauthorizedRequestFailsAndTokenIsNotEchoed() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.expectedAuthorization = "Bearer secret";
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient anonymous = new HttpMcpClient(config(server.baseUrl()));
            try {
                anonymous.connect();
                try {
                    anonymous.listTools();
                    Assertions.fail("Expected HTTP 401 without a token");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("401"));
                    Assertions.assertFalse(expected.getMessage().contains("secret"));
                }
            } finally {
                anonymous.close();
            }
            HttpMcpConfig authenticatedConfig = config(server.baseUrl());
            authenticatedConfig.setTokenReference("auth");
            HttpMcpClient authenticated = new HttpMcpClient(authenticatedConfig,
                new StaticTokenSource("secret"));
            try {
                authenticated.connect();
                String reply = authenticated.listTools();
                Assertions.assertEquals("{}", reply);
                Assertions.assertEquals("Bearer secret", handler.authorization);
            } finally {
                authenticated.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void cancellationAbortsPendingRequest() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.waitForRelease = true;
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                CancellationRunner runner = new CancellationRunner(client);
                Thread worker = new Thread(runner, "tetherolide-http-mcp-cancel-test");
                worker.start();
                Assertions.assertTrue(handler.received.await(5, java.util.concurrent.TimeUnit.SECONDS));
                client.cancelAll();
                worker.join(5000);
                Assertions.assertFalse(worker.isAlive());
                Assertions.assertTrue(runner.error.contains("cancelled"));
            } finally {
                handler.release.countDown();
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void echoesAssignedSessionIdOnLaterRequests() throws Exception {
        SessionHandler handler = new SessionHandler();
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpMcpClient client = new HttpMcpClient(config(server.baseUrl()));
            try {
                client.connect();
                client.initialize();
                String reply = client.listTools();
                Assertions.assertTrue(reply.contains("\"tools\":[]"));
                Assertions.assertEquals("session-42", handler.lastSessionId);
                Assertions.assertEquals("session-42", handler.notifySessionId);
            } finally {
                client.close();
            }
        } finally {
            server.stop();
        }
    }

    private static HttpMcpConfig config(String endpoint) {
        HttpMcpConfig config = new HttpMcpConfig();
        config.setEndpoint(endpoint);
        config.setProtocolVersion("2025-06-18");
        return config;
    }

    /** Server that assigns a session on initialize and requires it on later calls. */
    private static class SessionHandler implements HttpHandler {

        private boolean initialized;
        volatile String lastSessionId = "";
        volatile String notifySessionId = "";

        public void handle(HttpExchange exchange) throws IOException {
            String body = readBody(exchange);
            List<String> sessions = exchange.getRequestHeaders().get("Mcp-Session-Id");
            String session = sessions == null || sessions.isEmpty() ? "" : sessions.get(0);
            String id = McpJson.field(body, "id");
            String method = McpJson.field(body, "method");
            if ("notifications/initialized".equals(method)) {
                notifySessionId = session;
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
                return;
            }
            if (!initialized) {
                initialized = true;
                String reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                    + ",\"result\":{\"protocolVersion\":\"2025-06-18\"}}";
                send(exchange, reply, "session-42");
                return;
            }
            if (!"session-42".equals(session)) {
                lastSessionId = session;
                exchange.sendResponseHeaders(400, -1);
                exchange.close();
                return;
            }
            lastSessionId = session;
            String reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"tools\":[]}}";
            send(exchange, reply, "");
        }

        private static void send(HttpExchange exchange, String reply, String session)
                throws IOException {
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            if (session.length() > 0) {
                exchange.getResponseHeaders().set("Mcp-Session-Id", session);
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(bytes);
            } finally {
                output.close();
            }
            exchange.close();
        }

        private static String readBody(HttpExchange exchange) throws IOException {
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

    private static class CancellationRunner implements Runnable {

        private final HttpMcpClient client;
        private volatile String error = "";

        CancellationRunner(HttpMcpClient clientValue) {
            this.client = clientValue;
        }

        public void run() {
            try {
                client.listTools();
            } catch (IOException failure) {
                error = failure.getMessage();
            }
        }
    }
}
