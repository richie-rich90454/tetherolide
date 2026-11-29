package com.tetherolide.failure;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** Loopback HTTP fixture that records the request and returns a scripted response. */
public final class FailureHttpFixture {

    private final HttpServer server;
    private final ScriptedHandler handler;

    public FailureHttpFixture(int status, String retryAfter, String body) throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.handler = new ScriptedHandler(status, retryAfter, body);
        this.server.createContext("/", this.handler);
        this.server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    public String authorization() {
        return this.handler.authorization;
    }

    public void stop() {
        this.server.stop(0);
    }

    private static final class ScriptedHandler implements HttpHandler {

        private final int status;
        private final String retryAfter;
        private final byte[] body;
        private volatile String authorization;

        ScriptedHandler(int value, String header, String text) {
            this.status = value;
            this.retryAfter = header;
            this.body = text.getBytes(StandardCharsets.UTF_8);
        }

        public void handle(HttpExchange exchange) throws IOException {
            this.authorization = exchange.getRequestHeaders().getFirst("Authorization");
            try {
                if (this.retryAfter != null && this.retryAfter.length() > 0) {
                    exchange.getResponseHeaders().add("Retry-After", this.retryAfter);
                }
                exchange.sendResponseHeaders(this.status, this.body.length);
                OutputStream output = exchange.getResponseBody();
                try {
                    output.write(this.body);
                } finally {
                    output.close();
                }
            } finally {
                exchange.close();
            }
        }
    }
}
