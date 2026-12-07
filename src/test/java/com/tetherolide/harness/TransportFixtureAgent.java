package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/** Deterministic local agent for transport lifecycle, stderr, and request-id tests. */
public final class TransportFixtureAgent {

    private TransportFixtureAgent() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "jsonrpc";
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        if ("stderr".equals(mode)) {
            StringBuilder chunk = new StringBuilder();
            for (int index = 0; index < 1024; index++) {
                chunk.append('e');
            }
            for (int index = 0; index < 256; index++) {
                System.err.println(chunk);
            }
            System.err.flush();
        }
        String line = reader.readLine();
        while (line != null) {
            String id = McpJson.field(line, "id");
            String method = McpJson.field(line, "method");
            if ("exit".equals(mode)) {
                System.exit(0);
            } else if ("stderr".equals(mode)) {
                writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
            } else if ("jsonrpc".equals(mode)) {
                boolean present = line.indexOf("\"jsonrpc\":\"2.0\"") >= 0;
                writer.println("{\"method\":\"fixture/jsonrpc\",\"params\":{\"present\":"
                    + present + "}}");
                writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
            } else if ("no-jsonrpc-response".equals(mode)) {
                writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
            } else if ("approval".equals(mode)) {
                if (id.length() > 0 && method.length() == 0) {
                    writer.println("{\"method\":\"fixture/response\",\"params\":{\"id\":"
                        + McpJson.quote(id) + "}}");
                } else if ("approval/request".equals(method)) {
                    writer.println("{\"id\":\"req-7\",\"method\":\"approval/request\","
                        + "\"params\":{\"toolName\":\"shell\"}}");
                } else if (id.length() > 0) {
                    writer.println("{\"id\":" + id + ",\"result\":{}}");
                }
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"result\":{}}");
            }
            line = reader.readLine();
        }
    }
}
