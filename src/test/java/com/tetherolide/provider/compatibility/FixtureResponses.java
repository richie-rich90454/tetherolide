package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Shared response writing for the named fixture handlers. */
final class FixtureResponses {

    private FixtureResponses() {
    }

    static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    static void sendStream(HttpExchange exchange, String body) throws IOException {
        exchange.sendResponseHeaders(200, 0);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(body.getBytes(StandardCharsets.UTF_8));
            output.flush();
        } finally {
            output.close();
        }
        exchange.close();
    }

    static void drain(HttpExchange exchange) throws IOException {
        byte[] buffer = new byte[4096];
        while (exchange.getRequestBody().read(buffer) >= 0) {
            // Discard the request body so the exchange can be reused.
        }
    }
}
