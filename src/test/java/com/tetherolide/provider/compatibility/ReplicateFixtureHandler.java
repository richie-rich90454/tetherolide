package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves a completed Replicate prediction so the polling path stays bounded. */
final class ReplicateFixtureHandler implements HttpHandler {

    private static final String PREDICTION =
        "{\"id\":\"pred-1\",\"status\":\"succeeded\",\"output\":[\"Hello\"],"
        + "\"metrics\":{\"input_token_count\":5,\"output_token_count\":1}}";

    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        FixtureResponses.drain(exchange);
        if ("DELETE".equals(method)) {
            FixtureResponses.send(exchange, 200, "{\"id\":\"pred-1\",\"status\":\"canceled\"}");
            return;
        }
        FixtureResponses.send(exchange, 200, PREDICTION);
    }
}
