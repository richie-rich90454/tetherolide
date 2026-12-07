package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/**
 * Deterministic local ACP agent that emits every typed session update, an
 * error result and a permission request. Mode "prompt-error" answers the
 * prompt with a JSON-RPC error instead.
 */
public final class AcpTypedFixtureAgent {

    private static final String SESSION_ID = "s-typed";

    private AcpTypedFixtureAgent() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "events";
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = McpJson.field(line, "id");
            String method = McpJson.field(line, "method");
            if (id.length() > 0 && method.length() == 0) {
                writer.println("{\"method\":\"fixture/response\",\"params\":{\"id\":"
                    + McpJson.quote(id) + "}}");
            } else if (line.indexOf("session/new") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"sessionId\":"
                    + McpJson.quote(SESSION_ID) + "}}");
            } else if (line.indexOf("initialize") >= 0 && id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":1}}");
            } else if (line.indexOf("session/prompt") >= 0) {
                if ("prompt-error".equals(mode)) {
                    emitPermission(writer);
                    writer.println("{\"id\":" + id + ",\"error\":{\"code\":-32000,"
                        + "\"message\":\"Bearer secret-token-value\"}}");
                } else {
                    emitPermission(writer);
                    emitSessionUpdates(writer);
                    emitError(writer);
                    writer.println("{\"id\":" + id
                        + ",\"result\":{\"stopReason\":\"end_turn\"}}");
                }
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }

    private static void emitPermission(PrintWriter writer) {
        writer.println("{\"id\":\"perm-1\",\"method\":\"session/request_permission\","
            + "\"params\":{\"toolCall\":{\"title\":\"shell\"},"
            + "\"options\":[{\"optionId\":\"allow\",\"name\":\"Allow\"}]}}");
    }

    private static void emitSessionUpdates(PrintWriter writer) {
        writer.println(update("{\"sessionUpdate\":\"tool_call\",\"toolCallId\":\"call-1\","
            + "\"title\":\"read file\",\"kind\":\"read\",\"status\":\"pending\","
            + "\"locations\":[{\"path\":\"src/Main.java\"}]}"));
        writer.println(update("{\"sessionUpdate\":\"tool_call_update\",\"toolCallId\":\"call-1\","
            + "\"status\":\"completed\",\"locations\":[{\"path\":\"src/Main.java\"}]}"));
        writer.println(update("{\"sessionUpdate\":\"plan\",\"entries\":["
            + "{\"content\":\"Inspect code\",\"status\":\"pending\"},"
            + "{\"content\":\"Apply fix\",\"status\":\"pending\"}]}"));
        writer.println(update("{\"sessionUpdate\":\"agent_message_chunk\","
            + "\"content\":{\"type\":\"text\",\"text\":\"hello from agent\"}}"));
        writer.println(update("{\"sessionUpdate\":\"usage_update\",\"used\":1234,"
            + "\"size\":200000}"));
    }

    private static void emitError(PrintWriter writer) {
        writer.println("{\"method\":\"session/error\",\"params\":{\"sessionId\":"
            + McpJson.quote(SESSION_ID) + ",\"error\":{\"code\":-32601,"
            + "\"message\":\"Bearer secret-token-value\"}}}");
    }

    private static String update(String updateJson) {
        return "{\"method\":\"session/update\",\"params\":{\"sessionId\":"
            + McpJson.quote(SESSION_ID) + ",\"update\":" + updateJson + "}}";
    }
}
