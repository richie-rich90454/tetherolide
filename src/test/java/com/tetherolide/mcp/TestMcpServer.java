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
        State state = new State();
        String line = reader.readLine();
        while (line != null) {
            String method = McpJson.field(line, "method");
            String id = McpJson.field(line, "id");
            String reply = dispatch(mode, line, method, state, writer);
            if (id.length() > 0) {
                writeReply(writer, id, reply);
            }
            line = reader.readLine();
        }
    }

    private static String dispatch(String mode, String line, String method, State state,
            PrintWriter writer) {
        if ("initialize".equals(method)) {
            return initialize(mode, line);
        }
        if ("tools/list".equals(method)) {
            return listTools(state);
        }
        if ("tools/call".equals(method)) {
            return "{\"content\":[{\"text\":\"ok\"}]}";
        }
        if ("resources/list".equals(method)) {
            return listResources(mode, line, state);
        }
        if ("resources/templates/list".equals(method)) {
            return "{\"resourceTemplates\":[{\"uriTemplate\":\"file:///{path}\","
                + "\"name\":\"Any file\"}]}";
        }
        if ("resources/read".equals(method)) {
            String uri = McpJson.field(line, "uri");
            return "{\"contents\":[{\"uri\":" + McpJson.quote(uri)
                + ",\"mimeType\":\"text/plain\",\"text\":"
                + McpJson.quote("body:" + uri) + "}]}";
        }
        if ("resources/subscribe".equals(method) || "resources/unsubscribe".equals(method)) {
            return "{}";
        }
        if ("prompts/list".equals(method)) {
            return listPrompts(state);
        }
        if ("prompts/get".equals(method)) {
            String name = McpJson.field(line, "name");
            return "{\"description\":" + McpJson.quote("Prompt " + name)
                + ",\"messages\":[{\"role\":\"user\",\"content\":"
                + "{\"type\":\"text\",\"text\":\"hello\"}}]}";
        }
        return testNotifications(method, state, writer);
    }

    private static String initialize(String mode, String line) {
        String version = "2025-06-18";
        if ("echo-version".equals(mode)) {
            version = McpJson.field(line, "protocolVersion");
        } else if ("old-version".equals(mode)) {
            version = "2024-11-05";
        }
        return "{\"protocolVersion\":" + McpJson.quote(version)
            + ",\"capabilities\":{\"resources\":{\"subscribe\":true},"
            + "\"prompts\":{}},\"serverInfo\":{\"name\":\"fixture\",\"version\":\"1\"}}";
    }

    private static String listTools(State state) {
        if (state.notified) {
            return "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\"},"
                + "{\"name\":\"echo2\",\"description\":\"added later\"}]}";
        }
        return "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\"}]}";
    }

    private static String listResources(String mode, String line, State state) {
        String cursor = McpJson.field(line, "cursor");
        if ("endless-pages".equals(mode)) {
            return "{\"resources\":[{\"uri\":\"file:///loop.txt\",\"name\":\"loop\"}],"
                + "\"nextCursor\":\"more\"}";
        }
        if (cursor.length() > 0) {
            return "{\"resources\":[{\"uri\":\"file:///b.txt\",\"name\":\"B\"}]}";
        }
        String extra = state.resourcesChanged
            ? ",{\"uri\":\"file:///c.txt\",\"name\":\"C\"}" : "";
        return "{\"resources\":[{\"uri\":\"file:///a.txt\",\"name\":\"A\","
            + "\"mimeType\":\"text/plain\"}" + extra + "],\"nextCursor\":\"page2\"}";
    }

    private static String listPrompts(State state) {
        String extra = state.promptsChanged
            ? ",{\"name\":\"translate\",\"description\":\"Translate\"}" : "";
        return "{\"prompts\":[{\"name\":\"summarize\",\"description\":\"Summarize\","
            + "\"arguments\":[{\"name\":\"text\",\"required\":true}]}" + extra + "]}";
    }

    private static String testNotifications(String method, State state, PrintWriter writer) {
        if ("test/emit_notification".equals(method)) {
            writer.println("{\"jsonrpc\":\"2.0\","
                + "\"method\":\"notifications/tools/list_changed\",\"params\":{}}");
            state.notified = true;
            return "{}";
        }
        if ("test/emit_progress".equals(method)) {
            writer.println("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\","
                + "\"params\":{\"progress\":1,\"total\":2}}");
            return "{}";
        }
        if ("test/emit_resources".equals(method)) {
            writer.println("{\"jsonrpc\":\"2.0\","
                + "\"method\":\"notifications/resources/list_changed\",\"params\":{}}");
            state.resourcesChanged = true;
            return "{}";
        }
        if ("test/emit_prompts".equals(method)) {
            writer.println("{\"jsonrpc\":\"2.0\","
                + "\"method\":\"notifications/prompts/list_changed\",\"params\":{}}");
            state.promptsChanged = true;
            return "{}";
        }
        return null;
    }

    private static void writeReply(PrintWriter writer, String id, String reply) {
        if (reply == null) {
            writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"error\":{\"code\":-32601,\"message\":\"method not found\"}}");
        } else {
            writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + reply + "}");
        }
    }

    /** Mutable notification flags for one server session. */
    private static final class State {
        private boolean notified;
        private boolean resourcesChanged;
        private boolean promptsChanged;
    }
}
