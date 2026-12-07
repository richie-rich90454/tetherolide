package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Routes fixture paths to named handlers and can force one chat failure. */
final class FixtureDispatchHandler implements HttpHandler {

    private final ModelsHandler models = new ModelsHandler();
    private final ChatCompletionsHandler chat = new ChatCompletionsHandler();
    private final MessagesHandler messages = new MessagesHandler();
    private final OllamaTagsHandler tags = new OllamaTagsHandler();
    private final OllamaChatHandler ollamaChat = new OllamaChatHandler();
    private final ResponsesSseHandler responses = new ResponsesSseHandler();
    private final GeminiSseHandler gemini = new GeminiSseHandler();
    private final BedrockConverseHandler bedrock = new BedrockConverseHandler();
    private volatile boolean failNextChat;

    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        // Bedrock discovery shares the /models suffix but uses its own summary shape.
        if ("GET".equals(method) && path.endsWith("/foundation-models")) {
            FixtureResponses.send(exchange, 200, "{\"modelSummaries\":[{\"modelId\":"
                + "\"fixture-model\",\"modelName\":\"Fixture model\"}]}");
            return;
        }
        if ("GET".equals(method) && path.endsWith("/models")) {
            models.handle(exchange);
            return;
        }
        if ("POST".equals(method) && path.indexOf("/converse") >= 0) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"message\":\"fixture failure\"}");
            } else {
                bedrock.handle(exchange);
            }
            return;
        }
        if ("GET".equals(method) && path.endsWith("/api/tags")) {
            tags.handle(exchange);
            return;
        }
        if ("POST".equals(method) && path.endsWith("/chat/completions")) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"error\":\"fixture failure\"}");
            } else {
                chat.handle(exchange);
            }
            return;
        }
        if ("POST".equals(method) && path.endsWith("/v1/messages")) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"error\":\"fixture failure\"}");
            } else {
                messages.handle(exchange);
            }
            return;
        }
        if ("POST".equals(method) && path.endsWith("/responses")) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"error\":\"fixture failure\"}");
            } else {
                responses.handle(exchange);
            }
            return;
        }
        if ("POST".equals(method) && (path.indexOf(":streamGenerateContent") >= 0
                || path.indexOf(":generateContent") >= 0)) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"error\":\"fixture failure\"}");
            } else {
                gemini.handle(exchange);
            }
            return;
        }
        if ("POST".equals(method) && path.endsWith("/api/chat")) {
            if (consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"error\":\"fixture failure\"}");
            } else {
                ollamaChat.handle(exchange);
            }
            return;
        }
        FixtureResponses.drain(exchange);
        FixtureResponses.send(exchange, 404, "{\"error\":\"unmapped fixture path\"}");
    }

    void failNextChat() {
        failNextChat = true;
    }

    private boolean consumeFailure() {
        boolean value = failNextChat;
        failNextChat = false;
        return value;
    }
}
