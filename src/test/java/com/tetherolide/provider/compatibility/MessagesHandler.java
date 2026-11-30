package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves canned Anthropic Messages SSE. */
final class MessagesHandler implements HttpHandler {

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.sendStream(exchange, FixturePayloads.ANTHROPIC_SSE);
    }
}
