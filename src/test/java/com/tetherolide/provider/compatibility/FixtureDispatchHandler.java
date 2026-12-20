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
    private final ReplicateFixtureHandler replicate = new ReplicateFixtureHandler();
    private final WatsonxFixtureHandler watsonx = new WatsonxFixtureHandler();
    private volatile boolean failNextChat;

    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (dispatchModels(exchange, method, path)) {
            return;
        }
        if (dispatchBedrock(exchange, method, path)) {
            return;
        }
        if (dispatchOllamaTags(exchange, method, path)) {
            return;
        }
        if (dispatchChat(exchange, method, path)) {
            return;
        }
        if (dispatchGemini(exchange, method, path)) {
            return;
        }
        if (dispatchOllamaChat(exchange, method, path)) {
            return;
        }
        FixtureResponses.drain(exchange);
        FixtureResponses.send(exchange, 404, "{\"error\":\"unmapped fixture path\"}");
    }

    private boolean dispatchModels(HttpExchange exchange, String method, String path)
            throws IOException {
        if (path.indexOf("/v1/predictions") >= 0) {
            if ("POST".equals(method) && consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"detail\":\"fixture failure\"}");
            } else {
                replicate.handle(exchange);
            }
            return true;
        }
        if (path.indexOf("/ml/v1/") >= 0 || path.endsWith("/identity/token")) {
            if ("POST".equals(method) && path.endsWith("/text/chat") && consumeFailure()) {
                FixtureResponses.drain(exchange);
                FixtureResponses.send(exchange, 500, "{\"errors\":[{\"message\":\"fixture\"}]}");
            } else {
                watsonx.handle(exchange);
            }
            return true;
        }
        // Bedrock discovery shares the /models suffix but uses its own summary shape.
        if ("GET".equals(method) && path.endsWith("/foundation-models")) {
            FixtureResponses.send(exchange, 200, "{\"modelSummaries\":[{\"modelId\":"
                + "\"fixture-model\",\"modelName\":\"Fixture model\"}]}");
            return true;
        }
        if ("GET".equals(method) && path.endsWith("/models")) {
            models.handle(exchange);
            return true;
        }
        return false;
    }

    private boolean dispatchBedrock(HttpExchange exchange, String method, String path)
            throws IOException {
        if ("POST".equals(method) && path.indexOf("/converse") >= 0) {
            handleUnlessFailing(exchange, "{\"message\":\"fixture failure\"}", bedrock);
            return true;
        }
        return false;
    }

    private boolean dispatchOllamaTags(HttpExchange exchange, String method, String path)
            throws IOException {
        if ("GET".equals(method) && path.endsWith("/api/tags")) {
            tags.handle(exchange);
            return true;
        }
        return false;
    }

    private boolean dispatchChat(HttpExchange exchange, String method, String path)
            throws IOException {
        if ("POST".equals(method) && path.endsWith("/chat/completions")) {
            handleUnlessFailing(exchange, "{\"error\":\"fixture failure\"}", chat);
            return true;
        }
        if ("POST".equals(method) && path.endsWith("/v1/messages")) {
            handleUnlessFailing(exchange, "{\"error\":\"fixture failure\"}", messages);
            return true;
        }
        if ("POST".equals(method) && path.endsWith("/responses")) {
            handleUnlessFailing(exchange, "{\"error\":\"fixture failure\"}", responses);
            return true;
        }
        return false;
    }

    private boolean dispatchGemini(HttpExchange exchange, String method, String path)
            throws IOException {
        if ("POST".equals(method) && (path.indexOf(":streamGenerateContent") >= 0
                || path.indexOf(":generateContent") >= 0)) {
            handleUnlessFailing(exchange, "{\"error\":\"fixture failure\"}", gemini);
            return true;
        }
        return false;
    }

    private boolean dispatchOllamaChat(HttpExchange exchange, String method, String path)
            throws IOException {
        if ("POST".equals(method) && path.endsWith("/api/chat")) {
            handleUnlessFailing(exchange, "{\"error\":\"fixture failure\"}", ollamaChat);
            return true;
        }
        return false;
    }

    /** Runs the handler unless this request must fail, in which case the failure body is sent. */
    private void handleUnlessFailing(HttpExchange exchange, String body, HttpHandler handler)
            throws IOException {
        if (!repliedFailure(exchange, body)) {
            handler.handle(exchange);
        }
    }

    /** Sends the fixture's failure body when the next chat must fail; true when it did. */
    private boolean repliedFailure(HttpExchange exchange, String body) throws IOException {
        if (!consumeFailure()) {
            return false;
        }
        FixtureResponses.drain(exchange);
        FixtureResponses.send(exchange, 500, body);
        return true;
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
