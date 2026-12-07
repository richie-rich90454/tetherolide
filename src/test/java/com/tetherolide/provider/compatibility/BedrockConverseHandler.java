package com.tetherolide.provider.compatibility;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves canned Bedrock Converse streaming events for the adapter-family matrix. */
final class BedrockConverseHandler implements HttpHandler {

    private static final String BODY =
        "event: messageStart\n"
        + "data: {\"messageStart\":{\"role\":\"assistant\"}}\n\n"
        + "event: contentBlockDelta\n"
        + "data: {\"contentBlockDelta\":{\"index\":0,\"delta\":{\"text\":\"Hello\"}}}\n\n"
        + "event: metadata\n"
        + "data: {\"metadata\":{\"usage\":{\"inputTokens\":5,\"outputTokens\":1,"
        + "\"totalTokens\":6}}}\n\n"
        + "event: messageStop\n"
        + "data: {\"messageStop\":{\"stopReason\":\"end_turn\"}}\n\n";

    public void handle(HttpExchange exchange) throws IOException {
        FixtureResponses.drain(exchange);
        FixtureResponses.sendStream(exchange, BODY);
    }
}
