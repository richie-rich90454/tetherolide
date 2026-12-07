package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves canned Gemini streamGenerateContent SSE for the adapter-family matrix. */
final class GeminiSseHandler implements HttpHandler {

    private static final String BODY =
        "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":"
        + "[{\"text\":\"Hello\"}]},\"finishReason\":\"STOP\"}],"
        + "\"usageMetadata\":{\"promptTokenCount\":5,\"candidatesTokenCount\":1,"
        + "\"totalTokenCount\":6}}\n\n";

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.sendStream(exchange, BODY);
    }
}
