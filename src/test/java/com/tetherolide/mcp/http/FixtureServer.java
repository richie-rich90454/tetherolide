package com.tetherolide.mcp.http;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;

/** Local HTTP server fixture bound to an ephemeral loopback port. */
final class FixtureServer {

    private final HttpServer server;

    FixtureServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
    }

    void stop() {
        server.stop(0);
    }
}
