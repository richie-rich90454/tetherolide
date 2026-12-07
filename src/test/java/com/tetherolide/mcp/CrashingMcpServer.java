package com.tetherolide.mcp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/**
 * Fixture MCP server that speaks just enough protocol to connect, then dies
 * without answering a crash request so pending calls must be failed by the client.
 */
public final class CrashingMcpServer {

    private CrashingMcpServer() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = McpJson.field(line, "id");
            String method = McpJson.field(line, "method");
            if ("test/crash".equals(method)) {
                Runtime.getRuntime().halt(3);
            } else if ("initialize".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id
                    + ",\"result\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"serverInfo\":{\"name\":\"crash\",\"version\":\"1\"}}}");
            } else if ("tools/list".equals(method)) {
                writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id
                    + ",\"result\":{\"tools\":[{\"name\":\"echo\","
                    + "\"description\":\"returns text\"}]}}");
            } else if (id.length() > 0) {
                writer.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }
}
