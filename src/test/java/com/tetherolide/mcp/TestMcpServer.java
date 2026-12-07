package com.tetherolide.mcp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/**
 * Deterministic local MCP server used only by tests. Optional first argument:
 * {@code echo-version} (negotiates the requested revision), {@code old-version}
 * (answers an older revision) or {@code endless-pages} (never stops paginating).
 */
public final class TestMcpServer {

    private TestMcpServer() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        boolean notified = false;
        boolean resourcesChanged = false;
        boolean promptsChanged = false;
        String line = reader.readLine();
        while (line != null) {
            String method = McpJson.field(line, "method");
            String id = McpJson.field(line, "id");
            String reply = null;
            if ("initialize".equals(method)) {
                String version = "2025-06-18";
                if ("echo-version".equals(mode)) {
                    version = McpJson.field(line, "protocolVersion");
                } else if ("old-version".equals(mode)) {
                    version = "2024-11-05";
                }
                reply = "{\"protocolVersion\":" + McpJson.quote(version)
                    + ",\"capabilities\":{\"resources\":{\"subscribe\":true},"
                    + "\"prompts\":{}},\"serverInfo\":{\"name\":\"fixture\",\"version\":\"1\"}}";
            } else if ("tools/list".equals(method)) {
                if (notified) {
                    reply = "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\"},"
                        + "{\"name\":\"echo2\",\"description\":\"added later\"}]}";
                } else {
                    reply = "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\"}]}";
                }
            } else if ("tools/call".equals(method)) {
                reply = "{\"content\":[{\"text\":\"ok\"}]}";
            } else if ("resources/list".equals(method)) {
                String cursor = McpJson.field(line, "cursor");
                if ("endless-pages".equals(mode)) {
                    reply = "{\"resources\":[{\"uri\":\"file:///loop.txt\",\"name\":\"loop\"}],"
                        + "\"nextCursor\":\"more\"}";
                } else if (cursor.length() == 0) {
                    String extra = resourcesChanged
                        ? ",{\"uri\":\"file:///c.txt\",\"name\":\"C\"}" : "";
                    reply = "{\"resources\":[{\"uri\":\"file:///a.txt\",\"name\":\"A\","
                        + "\"mimeType\":\"text/plain\"}" + extra
                        + "],\"nextCursor\":\"page2\"}";
                } else {
                    reply = "{\"resources\":[{\"uri\":\"file:///b.txt\",\"name\":\"B\"}]}";
                }
            } else if ("resources/templates/list".equals(method)) {
                reply = "{\"resourceTemplates\":[{\"uriTemplate\":\"file:///{path}\","
                    + "\"name\":\"Any file\"}]}";
            } else if ("resources/read".equals(method)) {
                String uri = McpJson.field(line, "uri");
                reply = "{\"contents\":[{\"uri\":" + McpJson.quote(uri)
                    + ",\"mimeType\":\"text/plain\",\"text\":"
                    + McpJson.quote("body:" + uri) + "}]}";
            } else if ("resources/subscribe".equals(method)
                    || "resources/unsubscribe".equals(method)) {
                reply = "{}";
            } else if ("prompts/list".equals(method)) {
                String extra = promptsChanged
                    ? ",{\"name\":\"translate\",\"description\":\"Translate\"}" : "";
                reply = "{\"prompts\":[{\"name\":\"summarize\",\"description\":\"Summarize\","
                    + "\"arguments\":[{\"name\":\"text\",\"required\":true}]}" + extra + "]}";
            } else if ("prompts/get".equals(method)) {
                String name = McpJson.field(line, "name");
                reply = "{\"description\":" + McpJson.quote("Prompt " + name)
                    + ",\"messages\":[{\"role\":\"user\",\"content\":"
                    + "{\"type\":\"text\",\"text\":\"hello\"}}]}";
            } else if ("test/emit_notification".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\","
                    + "\"method\":\"notifications/tools/list_changed\",\"params\":{}}");
                notified = true;
                reply = "{}";
            } else if ("test/emit_progress".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\","
                    + "\"params\":{\"progress\":1,\"total\":2}}");
                reply = "{}";
            } else if ("test/emit_resources".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\","
                    + "\"method\":\"notifications/resources/list_changed\",\"params\":{}}");
                resourcesChanged = true;
                reply = "{}";
            } else if ("test/emit_prompts".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\","
                    + "\"method\":\"notifications/prompts/list_changed\",\"params\":{}}");
                promptsChanged = true;
                reply = "{}";
            }
            if (id.length() > 0) {
                if (reply == null) {
                    writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id
                        + ",\"error\":{\"code\":-32601,\"message\":\"method not found\"}}");
                } else {
                    writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id
                        + ",\"result\":" + reply + "}");
                }
            }
            line = reader.readLine();
        }
    }
}
