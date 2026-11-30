package com.tetherolide.e2e;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Named local HTTP fixture for OpenAI-compatible discovery, streaming and errors. */
final class FixtureOpenAiHandler implements HttpHandler {

    static final String MODEL_ID = "fixture-chat-1";
    static final String ERROR_MODEL_ID = "rate-limit-model";
    static final String STREAMED_TEXT = "The harborlight rises.";
    static final long CACHED_TOKENS = 12L;

    private static final String MODELS_JSON =
        "{\"object\":\"list\",\"data\":["
        + "{\"id\":\"fixture-chat-1\",\"object\":\"model\",\"display_name\":\"Fixture chat\","
        + "\"fixture_vendor\":\"e2e\",\"context_window\":128000,"
        + "\"capabilities\":{\"tools\":true,\"vision\":false}},"
        + "{\"id\":\"rate-limit-model\",\"object\":\"model\",\"display_name\":\"Rate limit model\","
        + "\"fixture_vendor\":\"e2e\",\"context_window\":4096}"
        + "]}";

    private static final String STREAM_JSON =
        "data: {\"id\":\"chatcmpl-e2e\",\"object\":\"chat.completion.chunk\","
        + "\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"The \"},"
        + "\"finish_reason\":null}]}\n\n"
        + "data: {\"id\":\"chatcmpl-e2e\",\"object\":\"chat.completion.chunk\","
        + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"harborlight\"},"
        + "\"finish_reason\":null}]}\n\n"
        + "data: {\"id\":\"chatcmpl-e2e\",\"object\":\"chat.completion.chunk\","
        + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\" rises.\"},"
        + "\"finish_reason\":\"stop\"}]}\n\n"
        + "data: {\"id\":\"chatcmpl-e2e\",\"object\":\"chat.completion.chunk\",\"choices\":[],"
        + "\"usage\":{\"prompt_tokens\":40,\"completion_tokens\":6,"
        + "\"prompt_tokens_details\":{\"cached_tokens\":12}}}\n\n"
        + "data: [DONE]\n\n";

    private static final String ERROR_JSON =
        "{\"error\":{\"message\":\"rate limit reached\",\"type\":\"rate_limit_error\"}}";

    volatile String authorization = "";
    volatile String lastRequestBody = "";
    volatile int completions;

    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/models")) {
            respond(exchange, 200, MODELS_JSON, "application/json");
            return;
        }
        authorization = firstHeader(exchange, "Authorization");
        lastRequestBody = readBody(exchange);
        completions++;
        if (lastRequestBody.contains(ERROR_MODEL_ID)) {
            respond(exchange, 429, ERROR_JSON, "application/json");
            return;
        }
        respond(exchange, 200, STREAM_JSON, "text/event-stream");
    }

    private static void respond(HttpExchange exchange, int status, String payload, String type)
            throws IOException {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        while (true) {
            int count = exchange.getRequestBody().read(chunk);
            if (count < 0) {
                break;
            }
            buffer.write(chunk, 0, count);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String firstHeader(HttpExchange exchange, String name) {
        List<String> values = exchange.getRequestHeaders().get(name);
        if (values == null || values.size() == 0) {
            return "";
        }
        return values.get(0);
    }
}
