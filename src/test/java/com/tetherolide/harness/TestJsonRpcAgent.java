package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Deterministic local JSON-RPC agent used by harness tests. */
public final class TestJsonRpcAgent {

    private TestJsonRpcAgent() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = McpJson.field(line, "id");
            if (line.indexOf("session/prompt") >= 0) {
                writer.println("{\"method\":\"session/update\",\"params\":{\"text\":\"event\"}}");
                writer.println("{\"id\":" + id + ",\"result\":{\"stopReason\":\"end_turn\"}}");
            } else if (line.indexOf("turn/start") >= 0) {
                writer.println("{\"method\":\"turn/completed\",\"params\":{\"turn\":{\"status\":\"completed\"}}}");
                writer.println("{\"id\":" + id + ",\"result\":{\"turn\":{\"id\":\"turn-1\"}}}");
            } else if (line.indexOf("session/new") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"sessionId\":\"s-1\"}}");
            } else if (line.indexOf("thread/start") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"thread\":{\"id\":\"thr-1\"}}}");
            } else if (line.indexOf("\"initialize\"") >= 0 && id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":1}}");
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }
}
