package com.tetherolide.mcp.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Named handler that records requests and replays one configured MCP response. */
final class RpcHandler implements HttpHandler {

    String responseBody = "{}";
    String contentType = "application/json";
    String expectedAuthorization = "";
    String sessionIdToSend = "";
    String expectedSessionId = "";

    boolean waitForRelease = false;
    final CountDownLatch received = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);

    volatile String authorization = "";
    volatile String protocolVersion = "";
    volatile String sessionId = "";
    volatile String firstRequestBody = "";
    volatile String lastRequestBody = "";
    volatile int requestCount = 0;

    public void handle(HttpExchange exchange) throws IOException {
        String body = read(exchange);
        String auth = header(exchange, "Authorization");
        String version = header(exchange, "MCP-Protocol-Version");
        String session = header(exchange, "Mcp-Session-Id");
        sessionId = session;
        synchronized (this) {
            if (requestCount == 0) {
                firstRequestBody = body;
            }
            lastRequestBody = body;
            requestCount++;
        }
        authorization = auth;
        protocolVersion = version;
        received.countDown();
        if (waitForRelease) {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
        if (expectedAuthorization.length() > 0 && !expectedAuthorization.equals(auth)) {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
            return;
        }
        if (expectedSessionId.length() > 0 && !expectedSessionId.equals(session)) {
            exchange.sendResponseHeaders(400, -1);
            exchange.close();
            return;
        }
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        if (sessionIdToSend.length() > 0) {
            exchange.getResponseHeaders().set("Mcp-Session-Id", sessionIdToSend);
        }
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
