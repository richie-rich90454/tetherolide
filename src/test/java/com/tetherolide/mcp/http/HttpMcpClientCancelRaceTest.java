package com.tetherolide.mcp.http;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** A cancel issued while a request is still being sent must not be lost. */
public final class HttpMcpClientCancelRaceTest {

    @Test
    public void cancelDuringSendIsNotLost() throws Exception {
        RpcHandler handler = new RpcHandler();
        handler.waitForRelease = true;
        handler.responseBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
        FixtureServer server = new FixtureServer(handler);
        BlockingTokenSource tokens = new BlockingTokenSource();
        HttpMcpClient client = null;
        try {
            HttpMcpConfig config = new HttpMcpConfig();
            config.setEndpoint(server.baseUrl());
            config.setProtocolVersion("2025-06-18");
            config.setTokenReference("auth");
            client = new HttpMcpClient(config, tokens);
            client.connect();

            RequestRunner runner = new RequestRunner(client);
            Thread worker = new Thread(runner, "tetherolide-http-mcp-cancel-race-test");
            worker.start();

            Assertions.assertTrue(tokens.entered.await(5, TimeUnit.SECONDS));
            client.cancelAll();
            tokens.release.countDown();

            worker.join(8000);
            Assertions.assertFalse(worker.isAlive(), "The request did not observe the cancel");
            Assertions.assertTrue(runner.error.contains("cancelled"), runner.error);
        } finally {
            tokens.release.countDown();
            handler.release.countDown();
            if (client != null) {
                client.close();
            }
            server.stop();
        }
    }

    private static final class BlockingTokenSource implements TokenSource {

        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        public String token(String reference) throws IOException {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while resolving the token", error);
            }
            return "secret";
        }
    }

    private static final class RequestRunner implements Runnable {

        private final HttpMcpClient client;
        private volatile String error = "";

        RequestRunner(HttpMcpClient clientValue) {
            this.client = clientValue;
        }

        public void run() {
            try {
                this.client.listTools();
            } catch (IOException failure) {
                this.error = failure.getMessage() == null ? "" : failure.getMessage();
            }
        }
    }
}
