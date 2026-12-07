package com.tetherolide.mcp.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.mcp.McpJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Local HTTP server fixture bound to an ephemeral loopback port. */
public final class FixtureServer {

    private final HttpServer server;

    public FixtureServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
    }

    public void stop() {
        server.stop(0);
    }

    /** Small MCP server covering initialization, resources, prompts and tools. */
    public static final class McpHandler implements HttpHandler {

        public volatile String firstProtocolVersion = "";
        public volatile String lastProtocolVersion = "";
        public volatile String lastMethod = "";
        public volatile int requestCount;

        public void handle(HttpExchange exchange) throws IOException {
            String body = read(exchange);
            if (requestCount == 0) {
                firstProtocolVersion = header(exchange, "MCP-Protocol-Version");
            }
            lastProtocolVersion = header(exchange, "MCP-Protocol-Version");
            String method = McpJson.field(body, "method");
            String id = McpJson.field(body, "id");
            lastMethod = method;
            requestCount++;
            String result = "{}";
            if ("initialize".equals(method)) {
                result = "{\"protocolVersion\":\"2024-11-05\",\"capabilities\":"
                    + "{\"resources\":{\"subscribe\":true},\"prompts\":{}}}";
            } else if ("tools/list".equals(method)) {
                result = "{\"tools\":[{\"name\":\"echo\",\"description\":\"Echo tool\"}]}";
            } else if ("tools/call".equals(method)) {
                result = "{\"content\":[{\"text\":\"done\"}]}";
            } else if ("resources/list".equals(method)) {
                result = "{\"resources\":[{\"uri\":\"file:///http.txt\",\"name\":\"HTTP\"}]}";
            } else if ("resources/templates/list".equals(method)) {
                result = "{\"resourceTemplates\":[{\"uriTemplate\":\"file:///{path}\","
                    + "\"name\":\"Any\"}]}";
            } else if ("resources/read".equals(method)) {
                String uri = McpJson.field(body, "uri");
                result = "{\"contents\":[{\"uri\":" + McpJson.quote(uri)
                    + ",\"text\":\"http-body\"}]}";
            } else if ("prompts/list".equals(method)) {
                result = "{\"prompts\":[{\"name\":\"summarize\",\"description\":\"Summarize\"}]}";
            } else if ("prompts/get".equals(method)) {
                result = "{\"messages\":[{\"role\":\"user\",\"content\":"
                    + "{\"type\":\"text\",\"text\":\"hi\"}}]}";
            }
            String reply = id.length() == 0
                ? "{}" : "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}";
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
}
