package com.tetherolide.mcp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Deterministic local MCP server used only by tests. */
public final class TestMcpServer {

    private TestMcpServer() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = McpJson.field(line, "id");
            if (line.indexOf("tools/call") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"content\":[{\"text\":\"ok\"}]}}");
            } else if (line.indexOf("tools/list") >= 0) {
                writer.println("{\"id\":" + id + ",\"result\":{\"tools\":[{\"name\":\"echo\","
                    + "\"description\":\"returns text\"}]}}");
            } else if (line.indexOf("\"initialize\"") >= 0 && id.length() > 0) {
                writer.println("{\"id\":" + id
                    + ",\"result\":{\"protocolVersion\":\"2025-06-18\"}}");
            }
            line = reader.readLine();
        }
    }
}
