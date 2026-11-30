package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves canned OpenAI-compatible chat completion SSE. */
final class ChatCompletionsHandler implements HttpHandler {

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.sendStream(exchange, FixturePayloads.OPENAI_SSE);
    }
}
