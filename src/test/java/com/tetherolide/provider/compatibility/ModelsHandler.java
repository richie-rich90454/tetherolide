package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves OpenAI-style and Anthropic-style model discovery payloads. */
final class ModelsHandler implements HttpHandler {

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.send(exchange, 200, FixturePayloads.MODELS);
    }
}
