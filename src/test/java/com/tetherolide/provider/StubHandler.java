package com.tetherolide.provider;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Named HttpHandler fixture that records headers and replays a fixed payload. */
final class StubHandler implements HttpHandler {

    String modelsJson = "{}";
    String responseBody = "";
    int status = 200;
    boolean chunked;
    int delayMillis;
    int initialDelayMillis;

    String authorization = "";
    String apiKey = "";
    String anthropicVersion = "";
    String requestBody = "";
    String method = "";

    public void handle(HttpExchange exchange) throws IOException {
        method = exchange.getRequestMethod();
        authorization = header(exchange, "Authorization");
        apiKey = header(exchange, "x-api-key");
        anthropicVersion = header(exchange, "anthropic-version");
        requestBody = read(exchange);
        String payload = "GET".equals(method) ? modelsJson : responseBody;
        if (initialDelayMillis > 0) {
            pause(initialDelayMillis);
        }
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(this.status, chunked ? 0 : bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            if (chunked) {
                writeSlowly(output, payload);
            } else {
                output.write(bytes);
            }
        } finally {
            output.close();
        }
        exchange.close();
    }

    private void writeSlowly(OutputStream output, String payload) throws IOException {
        int start = 0;
        while (start <= payload.length()) {
            int end = payload.indexOf('\n', start);
            if (end < 0) {
                end = payload.length();
            }
            String line = payload.substring(start, end);
            output.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            output.flush();
            if (delayMillis > 0) {
                pause(delayMillis);
            }
            if (end == payload.length()) {
                break;
            }
            start = end + 1;
        }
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

    private void pause(int milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
