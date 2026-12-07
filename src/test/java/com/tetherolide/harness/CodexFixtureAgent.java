package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Deterministic local Codex App Server fixture with items and an approval request. */
public final class CodexFixtureAgent {

    private CodexFixtureAgent() {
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
            } else if (line.indexOf("thread/start") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"thread\":{\"id\":\"thr-1\"}}}");
            } else if (line.indexOf("turn/start") >= 0) {
                writer.println("{\"method\":\"item/completed\",\"params\":{\"item\":"
                    + "{\"type\":\"commandExecution\",\"aggregatedOutput\":\"ok\","
                    + "\"exitCode\":0}}}");
                writer.println("{\"method\":\"item/completed\",\"params\":{\"item\":"
                    + "{\"type\":\"fileChange\",\"changes\":[{\"path\":\"/tmp/out.txt\"}]}}}");
                writer.println("{\"id\":\"appr-1\",\"method\":\"execCommandApproval\","
                    + "\"params\":{\"callId\":\"call-1\",\"command\":[\"echo\",\"hi\"],"
                    + "\"reason\":\"needs approval\"}}");
                writer.println("{\"method\":\"turn/completed\",\"params\":"
                    + "{\"turn\":{\"status\":\"completed\"}}}");
                writer.println("{\"id\":" + id + ",\"result\":{\"turn\":{\"id\":\"turn-1\"}}}");
            } else if (line.indexOf("initialize") >= 0 && id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":1}}");
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }
}
