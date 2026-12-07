package com.tetherolide.plugin;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;

/**
 * Fixture plugin that answers normally until a crash request arrives, then dies
 * without a reply so the in-flight call can never be completed by the plugin.
 */
public final class CrashingPluginProcess {

    private CrashingPluginProcess() {
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        PrintWriter writer = new PrintWriter(System.out, true);
        String line = reader.readLine();
        while (line != null) {
            String id = PluginJson.field(line, "id");
            String method = PluginJson.field(line, "method");
            if ("crash".equals(method)) {
                Runtime.getRuntime().halt(3);
            } else if ("initialize".equals(method)) {
                writer.println("{\"id\":" + id + ",\"result\":{\"protocolVersion\":\"1\","
                    + "\"capabilities\":[\"tool:echo\"]}}");
            } else if ("tools/call".equals(method)) {
                String parameters = PluginJson.extractRaw(line, "params");
                String name = PluginJson.field(parameters, "name");
                if ("crash".equals(name)) {
                    Runtime.getRuntime().halt(3);
                }
                writer.println("{\"id\":" + id + ",\"result\":{\"output\":\"ok\"}}");
            } else if (id.length() > 0) {
                writer.println("{\"id\":" + id + ",\"error\":{\"code\":-32601,"
                    + "\"message\":\"unknown method\"}}");
            }
            line = reader.readLine();
        }
    }
}
