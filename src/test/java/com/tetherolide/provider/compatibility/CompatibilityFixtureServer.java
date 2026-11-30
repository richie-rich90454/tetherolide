package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;

/** One local JDK HttpServer for all adapter-family fixtures. */
final class CompatibilityFixtureServer {

    private final HttpServer server;
    private final FixtureDispatchHandler dispatch;

    CompatibilityFixtureServer() throws IOException {
        dispatch = new FixtureDispatchHandler();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", dispatch);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void failNextChat() {
        dispatch.failNextChat();
    }

    void stop() {
        server.stop(0);
    }
}
