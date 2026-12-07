package com.tetherolide.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** Local deterministic HTTP endpoint for provider and OAuth tests. */
final class AppHttpFixture implements AutoCloseable {

    private final HttpServer server;
    private final FixtureHandler handler;

    AppHttpFixture() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.handler = new FixtureHandler();
        this.server.createContext("/", handler);
        this.server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void setBody(String value) {
        handler.body = value;
    }

    String lastRequestBody() {
        return handler.requestBody;
    }

    public void close() {
        server.stop(0);
    }

    private static final class FixtureHandler implements HttpHandler {

        private volatile String body = "{}";
        private volatile String requestBody = "";

        public void handle(HttpExchange exchange) throws IOException {
            requestBody = new String(exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(bytes);
            } finally {
                output.close();
            }
            exchange.close();
        }
    }
}
