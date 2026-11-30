package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves the Ollama tag discovery payload. */
final class OllamaTagsHandler implements HttpHandler {

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.send(exchange, 200, FixturePayloads.OLLAMA_TAGS);
    }
}
