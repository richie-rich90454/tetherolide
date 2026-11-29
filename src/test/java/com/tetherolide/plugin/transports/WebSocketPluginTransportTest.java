package com.tetherolide.plugin.transports;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests the JDK WebSocket plugin transport against a minimal loopback WebSocket server. */
public class WebSocketPluginTransportTest {

    @Test
    public void requestRoundTripsOverWebSocket() throws Exception {
        WebSocketFixtureServer server = new WebSocketFixtureServer();
        try {
            WebSocketPluginTransport transport = new WebSocketPluginTransport(server.baseUrl());
            try {
                transport.connect();
                Assertions.assertTrue(transport.isConnected());
                Assertions.assertEquals("{\"method\":\"echo\"}",
                    transport.request("echo", "{\"x\":1}", 3000L));
                Assertions.assertTrue(server.received.await(5L, TimeUnit.SECONDS));
                Assertions.assertTrue(server.lastRequest.contains("\"id\":1"));
                Assertions.assertTrue(server.lastRequest.contains("\"method\":\"echo\""));
                Assertions.assertTrue(server.lastRequest.contains("\"params\":{\"x\":1}"));
            } finally {
                transport.close();
                Assertions.assertFalse(transport.isConnected());
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void notificationIsSentWithoutId() throws Exception {
        WebSocketFixtureServer server = new WebSocketFixtureServer();
        try {
            WebSocketPluginTransport transport = new WebSocketPluginTransport(server.baseUrl());
            try {
                transport.connect();
                transport.notify("notice", "{\"n\":1}");
                Assertions.assertTrue(server.received.await(5L, TimeUnit.SECONDS));
                Assertions.assertTrue(server.lastRequest.contains("\"method\":\"notice\""));
                Assertions.assertFalse(server.lastRequest.contains("\"id\""));
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void sendsBearerTokenOnHandshake() throws Exception {
        WebSocketFixtureServer server = new WebSocketFixtureServer();
        try {
            WebSocketPluginTransport transport = new WebSocketPluginTransport(
                server.baseUrl(), new FixedTokenSource("secret"), "primary");
            try {
                transport.connect();
                Assertions.assertEquals("{\"method\":\"ping\"}",
                    transport.request("ping", "{}", 3000L));
                Assertions.assertEquals("Bearer secret", server.authorization);
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void cancelUnblocksPendingRequest() throws Exception {
        WebSocketFixtureServer server = new WebSocketFixtureServer();
        server.silent = true;
        try {
            WebSocketPluginTransport transport = new WebSocketPluginTransport(server.baseUrl());
            try {
                transport.connect();
                RequestRunner runner = new RequestRunner(transport);
                Thread worker = new Thread(runner, "tetherolide-ws-transport-cancel-test");
                worker.start();
                Assertions.assertTrue(server.received.await(5L, TimeUnit.SECONDS));
                transport.cancel("1");
                worker.join(5000L);
                Assertions.assertFalse(worker.isAlive());
                Assertions.assertTrue(runner.error.contains("canceled"));
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void oversizedMessageIsBoundedAndDoesNotBreakLaterRequests() throws Exception {
        WebSocketFixtureServer server = new WebSocketFixtureServer();
        server.oversized = true;
        try {
            WebSocketPluginTransport transport = new WebSocketPluginTransport(server.baseUrl());
            try {
                transport.connect();
                try {
                    transport.request("large", "{}", 700L);
                    Assertions.fail("Expected the oversized message to be ignored");
                } catch (IOException expected) {
                    Assertions.assertTrue(expected.getMessage().contains("timed out"));
                }
                server.oversized = false;
                Assertions.assertEquals("{\"method\":\"small\"}",
                    transport.request("small", "{}", 3000L));
            } finally {
                transport.close();
            }
        } finally {
            server.stop();
        }
    }

    /** Named runner that records a failed request for the cancellation test. */
    private static final class RequestRunner implements Runnable {

        private final WebSocketPluginTransport transport;
        private volatile String error = "";

        RequestRunner(WebSocketPluginTransport transportValue) {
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
