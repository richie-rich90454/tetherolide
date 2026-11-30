package com.tetherolide.mcp.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.tetherolide.mcp.McpJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Named fixture that answers MCP methods with matching JSON-RPC ids. */
final class ManagerRpcHandler implements HttpHandler {

    volatile String authorization = "";

    public void handle(HttpExchange exchange) throws IOException {
        String body = read(exchange);
        authorization = header(exchange, "Authorization");
        String method = McpJson.field(body, "method");
        String id = McpJson.field(body, "id");
        String reply;
        if ("initialize".equals(method)) {
            reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"protocolVersion\":\"2025-06-18\"}}";
        } else if ("tools/list".equals(method)) {
            reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"tools\":[{\"name\":\"echo\","
                + "\"description\":\"Echo tool\"}]}}";
        } else if ("tools/call".equals(method)) {
            reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"content\":[{\"text\":\"done\"}]}}";
        } else {
            reply = "{}";
        }
        byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    private static String read(HttpExchange exchange) throws IOException {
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

    private static String header(HttpExchange exchange, String name) {
        List<String> values = exchange.getRequestHeaders().get(name);
        if (values == null || values.size() == 0) {
            return "";
        }
        return values.get(0);
    }
}
