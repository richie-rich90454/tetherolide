package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves canned Ollama newline-delimited chat output. */
final class OllamaChatHandler implements HttpHandler {

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.sendStream(exchange, FixturePayloads.OLLAMA_NDJSON);
    }
}
