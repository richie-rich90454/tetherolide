package com.tetherolide.mcp.http;

import java.io.IOException;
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

    private static HttpMcpConfig config(String endpoint) {
        HttpMcpConfig config = new HttpMcpConfig();
        config.setEndpoint(endpoint);
        config.setProtocolVersion("2025-06-18");
        return config;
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
