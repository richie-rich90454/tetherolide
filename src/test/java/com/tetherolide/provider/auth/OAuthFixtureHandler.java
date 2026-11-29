package com.tetherolide.provider.auth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Named handler that records OAuth requests and replays fixed or sequenced replies. */
final class OAuthFixtureHandler implements HttpHandler {

    String responseBody = "{}";
    String deviceJson = "{}";
    String[] sequence;
    int[] sequenceStatus;
    int status = 200;
    volatile int calls;
    volatile int tokenCalls;

    String method = "";
    String path = "";
    String query = "";
    String body = "";
    String contentType = "";

    public void handle(HttpExchange exchange) throws IOException {
        method = exchange.getRequestMethod();
        path = exchange.getRequestURI().getPath();
        query = exchange.getRequestURI().getRawQuery();
        body = read(exchange);
        contentType = header(exchange, "Content-Type");
        String reply = responseBody;
        int code = 200;
        if (path.endsWith("/device")) {
            reply = deviceJson;
        } else {
            code = status;
            if (sequence != null && tokenCalls < sequence.length) {
                reply = sequence[tokenCalls];
                if (sequenceStatus != null && tokenCalls < sequenceStatus.length) {
                    code = sequenceStatus[tokenCalls];
                }
            }
            tokenCalls++;
        }
        calls++;
        byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    private String read(HttpExchange exchange) throws IOException {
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

    private String header(HttpExchange exchange, String name) {
        List<String> values = exchange.getRequestHeaders().get(name);
        if (values == null || values.size() == 0) {
            return "";
        }
        return values.get(0);
    }
}
