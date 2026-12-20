package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves watsonx model specs, chat SSE and an IAM token for the matrix. */
final class WatsonxFixtureHandler implements HttpHandler {

    private static final String CHAT_SSE =
        "data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"},\"finish_reason\":\"\"}]}\n\n"
        + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],"
        + "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":1}}\n\n";

    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        FixtureResponses.drain(exchange);
        if ("GET".equals(method) && path.endsWith("/foundation_model_specs")) {
            FixtureResponses.send(exchange, 200,
                "{\"resources\":[{\"model_id\":\"fixture-model\",\"label\":\"Fixture\"}]}");
            return;
        }
        if (path.endsWith("/identity/token")) {
            FixtureResponses.send(exchange, 200,
                "{\"access_token\":\"fixture-iam-token\",\"expires_in\":3600}");
            return;
        }
        if ("POST".equals(method) && path.endsWith("/text/chat")) {
            FixtureResponses.sendStream(exchange, CHAT_SSE);
            return;
        }
        FixtureResponses.send(exchange, 404, "{\"error\":\"unmapped watsonx fixture path\"}");
    }
}
