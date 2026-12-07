package com.tetherolide.update;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local HTTP endpoint that records every requested path for update check tests. */
final class UpdateHttpFixture implements AutoCloseable {

    private final HttpServer server;
    private final RecordingHandler handler;

    UpdateHttpFixture() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.handler = new RecordingHandler();
        this.server.createContext("/", this.handler);
        this.server.start();
    }

    String url(String path) {
        return "http://127.0.0.1:" + this.server.getAddress().getPort() + path;
    }

    void respond(int status, String body) {
        this.handler.status = status;
        this.handler.body = body;
    }

    List<String> requestedPaths() {
        return new ArrayList<String>(this.handler.requested);
    }

    public void close() {
        this.server.stop(0);
    }

    private static final class RecordingHandler implements HttpHandler {

        private final List<String> requested =
            Collections.synchronizedList(new ArrayList<String>());
        private volatile int status = 200;
        private volatile String body = "";

        public void handle(HttpExchange exchange) throws IOException {
            this.requested.add(exchange.getRequestURI().getPath());
            byte[] bytes = this.body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(this.status, bytes.length);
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
