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
            writeStderrNoise();
        }
        String line = reader.readLine();
        while (line != null) {
            respond(writer, mode, line);
            line = reader.readLine();
        }
    }

    /** Writes 256 KiB of stderr so transport tests can check capture and backpressure. */
    private static void writeStderrNoise() {
        StringBuilder chunk = new StringBuilder();
        for (int index = 0; index < 1024; index++) {
            chunk.append('e');
        }
        for (int index = 0; index < 256; index++) {
            System.err.println(chunk);
        }
        System.err.flush();
    }

    private static void respond(PrintWriter writer, String mode, String line) {
        String id = McpJson.field(line, "id");
        String method = McpJson.field(line, "method");
        if ("exit".equals(mode)) {
            System.exit(0);
        } else if ("stderr".equals(mode)) {
            writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
        } else if ("jsonrpc".equals(mode)) {
            respondJsonrpc(writer, line, id);
        } else if ("no-jsonrpc-response".equals(mode)) {
            writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
        } else if ("approval".equals(mode)) {
            respondApproval(writer, id, method);
        } else if (id.length() > 0) {
            writer.println("{\"id\":" + id + ",\"result\":{}}");
        }
    }

    private static void respondJsonrpc(PrintWriter writer, String line, String id) {
        boolean present = line.indexOf("\"jsonrpc\":\"2.0\"") >= 0;
        writer.println("{\"method\":\"fixture/jsonrpc\",\"params\":{\"present\":"
            + present + "}}");
        writer.println("{\"id\":" + id + ",\"result\":{\"ok\":true}}");
    }

    private static void respondApproval(PrintWriter writer, String id, String method) {
        if (id.length() > 0 && method.length() == 0) {
            writer.println("{\"method\":\"fixture/response\",\"params\":{\"id\":"
                + McpJson.quote(id) + "}}");
        } else if ("approval/request".equals(method)) {
            writer.println("{\"id\":\"req-7\",\"method\":\"approval/request\","
                + "\"params\":{\"toolName\":\"shell\"}}");
        } else if (id.length() > 0) {
            writer.println("{\"id\":" + id + ",\"result\":{}}");
        }
    }
}
