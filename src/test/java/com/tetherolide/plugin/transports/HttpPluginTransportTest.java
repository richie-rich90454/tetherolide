package com.tetherolide.plugin.transports;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests HTTP JSON and SSE plugin transports against a loopback HttpServer fixture. */
public class HttpPluginTransportTest {

    @Test
    public void requestPostsJsonRpcAndReturnsResult() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"ok\":true}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                Assertions.assertTrue(transport.isConnected());
                String reply = transport.request("echo", "{\"x\":1}", 2000L);
                Assertions.assertEquals("{\"ok\":true}", reply);
                Assertions.assertTrue(handler.lastBody.contains("\"jsonrpc\":\"2.0\""));
                Assertions.assertTrue(handler.lastBody.contains("\"id\":1"));
                Assertions.assertTrue(handler.lastBody.contains("\"method\":\"echo\""));
                Assertions.assertTrue(handler.lastBody.contains("\"params\":{\"x\":1}"));
                Assertions.assertEquals("", handler.authorization);
            } finally {
                transport.close();
                Assertions.assertFalse(transport.isConnected());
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
            + "\"result\":{\"streamed\":true}}\n\n";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                Assertions.assertEquals("{\"streamed\":true}",
                    transport.request("poll", "{}", 2000L));
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void sendsBearerTokenFromNamedSource() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.expectedAuthorization = "Bearer secret";
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(
                server.baseUrl(), new FixedTokenSource("secret"), "primary");
            try {
                transport.connect();
                Assertions.assertEquals("{}", transport.request("ping", "{}", 2000L));
                Assertions.assertEquals("Bearer secret", handler.authorization);
            } finally {
                transport.close();
            }
            HttpPluginTransport anonymous = new HttpPluginTransport(server.baseUrl());
            try {
                anonymous.connect();
                try {
                    anonymous.request("ping", "{}", 2000L);
                    Assertions.fail("Expected HTTP 401 without a token");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("401"));
                    Assertions.assertFalse(expected.getMessage().contains("secret"));
                }
            } finally {
                anonymous.close();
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
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                try {
                    transport.request("poll", "{}", 3000L);
                    Assertions.fail("Expected an oversized SSE line to be rejected");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("256 KiB"));
                }
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void errorResponseSurfacesPluginMessage() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,"
            + "\"error\":{\"code\":-32000,\"message\":\"plugin failed\"}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                try {
                    transport.request("bad", "{}", 2000L);
                    Assertions.fail("Expected a JSON-RPC error");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("plugin failed"));
                }
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void errorResponseWithCredentialIsRedacted() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,"
            + "\"error\":{\"code\":-32000,\"message\":\"Bearer secret-token-value\"}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                try {
                    transport.request("bad", "{}", 2000L);
                    Assertions.fail("Expected a JSON-RPC error");
                } catch (IOException expected) {
                    Assertions.assertFalse(expected.getMessage().contains("secret-token-value"),
                        expected.getMessage());
                }
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void notificationPostsMessageWithoutId() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.responseBody = "{}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                transport.notify("notice", "{\"n\":1}");
                Assertions.assertEquals(1, handler.requestCount);
                Assertions.assertTrue(handler.lastBody.contains("\"method\":\"notice\""));
                Assertions.assertFalse(handler.lastBody.contains("\"id\""));
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void cancelUnblocksPendingRequest() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.waitForRelease = true;
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
        FixtureServer server = new FixtureServer(handler);
        try {
            HttpPluginTransport transport = new HttpPluginTransport(server.baseUrl());
            try {
                transport.connect();
                RequestRunner runner = new RequestRunner(transport);
                Thread worker = new Thread(runner, "tetherolide-http-transport-cancel-test");
                worker.start();
                Assertions.assertTrue(handler.received.await(5L, TimeUnit.SECONDS));
                transport.cancel("1");
                worker.join(5000L);
                Assertions.assertFalse(worker.isAlive());
                Assertions.assertTrue(runner.error.contains("canceled"));
            } finally {
                handler.release.countDown();
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    /** Named handler that records requests and replays one configured response. */
    private static final class RpcHandler implements HttpHandler {

        String responseBody = "{}";
        String contentType = "application/json";
        String expectedAuthorization = "";
        boolean waitForRelease = false;
        final CountDownLatch received = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile String authorization = "";
        volatile String lastBody = "";
        volatile int requestCount = 0;

        public void handle(HttpExchange exchange) throws IOException {
            String body = read(exchange);
            String auth = header(exchange, "Authorization");
            synchronized (this) {
                lastBody = body;
                requestCount++;
            }
            authorization = auth;
            received.countDown();
            if (waitForRelease) {
                try {
                    release.await(5L, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
            if (expectedAuthorization.length() > 0 && !expectedAuthorization.equals(auth)) {
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(bytes);
            } finally {
                output.close();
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

        private static String header(HttpExchange exchange, String name) {
            List<String> values = exchange.getRequestHeaders().get(name);
            if (values == null || values.size() == 0) {
                return "";
            }
            return values.get(0);
        }
    }

    /** Local HTTP server bound to an ephemeral loopback port. */
    private static final class FixtureServer {

        private final HttpServer server;

        FixtureServer(HttpHandler handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", handler);
            server.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/plugin";
        }

        void stop() {
            server.stop(0);
        }
    }

    /** Named runner that records a failed request for the cancellation test. */
    private static final class RequestRunner implements Runnable {

        private final HttpPluginTransport transport;
        private volatile String error = "";

        RequestRunner(HttpPluginTransport transportValue) {
            this.transport = transportValue;
        }

        public void run() {
            try {
                transport.request("slow", "{}", 10000L);
            } catch (IOException failure) {
                error = failure.getMessage();
            }
        }
    }
}
