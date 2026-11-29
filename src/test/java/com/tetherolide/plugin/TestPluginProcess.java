package com.tetherolide.plugin;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/** Deterministic local JSON-RPC plugin used by the plugin tests. */
public final class TestPluginProcess {

    private TestPluginProcess() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(System.in, StandardCharsets.UTF_8));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = PluginJson.field(line, "id");
            String method = PluginJson.field(line, "method");
            if ("initialize".equals(method)) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":\"1\","
                    + "\"capabilities\":[\"tool:echo\"]}}");
            } else if ("tools/call".equals(method)) {
                answerToolCall(writer, id, line);
            } else if ("slow".equals(method)) {
                Thread.sleep(3000L);
                writer.println("{\"id\":" + id + ",\"result\":{\"output\":\"slow-done\"}}");
            } else if ("noisy".equals(method)) {
                writeNoise();
                writer.println("{\"id\":" + id + ",\"result\":{\"output\":\"noisy-done\"}}");
            } else if ("$/cancel".equals(method)) {
                writer.println("{\"method\":\"$/cancelled\",\"params\":{}}");
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"error\":{\"code\":-32601,"
                    + "\"message\":\"unknown method\"}}");
            }
            line = reader.readLine();
        }
    }

    private static void answerToolCall(PrintWriter writer, String id, String line) {
        String parameters = PluginJson.extractRaw(line, "params");
        String name = PluginJson.field(parameters, "name");
        if ("echo".equals(name)) {
            String arguments = PluginJson.extractRaw(parameters, "arguments");
            writer.println("{\"id\":" + id + ",\"result\":{\"output\":"
                + PluginJson.quote(arguments) + "}}");
        } else {
            writer.println("{\"id\":" + id + ",\"error\":{\"code\":-32602,"
                + "\"message\":\"unknown tool\"}}");
        }
    }

    private static void writeNoise() {
        StringBuilder block = new StringBuilder();
        for (int index = 0; index < 1024; index++) {
            block.append('x');
        }
        String text = block.toString();
        for (int index = 0; index < 400; index++) {
            System.err.println(text);
        }
    }
}
