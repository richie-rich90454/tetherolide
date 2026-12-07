package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Deterministic local ACP agent that emits a tool update and a permission request. */
public final class AcpFixtureAgent {

    private AcpFixtureAgent() {
    }

    public static void main(String[] args) throws Exception {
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
                writer.println("{\"id\":" + id + ",\"result\":{\"sessionId\":\"s-1\"}}");
            } else if (line.indexOf("session/prompt") >= 0) {
                writer.println("{\"method\":\"session/update\",\"params\":{\"update\":"
                    + "{\"sessionUpdate\":\"tool_call\",\"title\":\"shell\"}}}");
                writer.println("{\"id\":\"perm-1\",\"method\":\"session/request_permission\","
                    + "\"params\":{\"toolCall\":{\"title\":\"shell\"},"
                    + "\"options\":[{\"optionId\":\"allow\",\"name\":\"Allow\"},"
                    + "{\"optionId\":\"reject\",\"name\":\"Reject\"}]}}");
                writer.println("{\"id\":" + id + ",\"result\":{\"stopReason\":\"end_turn\"}}");
            } else if (line.indexOf("initialize") >= 0 && id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":1}}");
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }
}
