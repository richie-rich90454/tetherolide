package com.tetherolide.provider.auth;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;

/** Local HTTP fixture for OAuth tests; no live provider is contacted. */
final class AuthFixtureServer implements AutoCloseable {

    private final HttpServer server;

    AuthFixtureServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void close() {
        server.stop(0);
    }
}
