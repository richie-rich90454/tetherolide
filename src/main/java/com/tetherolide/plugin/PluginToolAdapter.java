package com.tetherolide.plugin;

import com.tetherolide.plugin.transports.PluginTransport;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;

/** Exposes one declared plugin tool through the native tool contract. */
public final class PluginToolAdapter implements Tool {

    private static final String TOOL_CAPABILITY = "tool:";
    private static final long TIMEOUT_MILLIS = 30000L;

    private final PluginManifest manifest;
    private final PluginTransport transport;
    private final String toolName;

    public PluginToolAdapter(PluginManifest manifestValue, PluginProcess processValue,
            String toolNameValue) {
        this.manifest = manifestValue;
        this.transport = new ProcessTransport(processValue);
        this.toolName = toolNameValue == null ? "" : toolNameValue;
    }

    public PluginToolAdapter(PluginManifest manifestValue, PluginTransport transportValue,
            String toolNameValue) {
        this.manifest = manifestValue;
        this.transport = transportValue;
        this.toolName = toolNameValue == null ? "" : toolNameValue;
    }

    public String name() {
        return "plugin_" + manifest.getId() + "_" + toolName;
    }

    public String description() {
        return "Plugin tool " + toolName + " from " + manifest.getName();
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\"}";
    }

    public ToolResult execute(String argumentsJson) {
        if (!manifest.isTrusted()) {
            return ToolResult.failure("Untrusted plugin tools are denied by policy");
        }
        if (!manifest.getCapabilities().contains(TOOL_CAPABILITY + toolName)) {
            return ToolResult.failure("Plugin does not declare tool " + toolName);
        }
        if (!manifest.getPermissions().contains(TOOL_CAPABILITY + toolName)) {
            return ToolResult.failure("Plugin does not declare permission " + TOOL_CAPABILITY + toolName);
        }
        if (transport == null || !transport.isConnected()) {
            return ToolResult.failure("Plugin is not connected");
        }
        String arguments = argumentsJson == null || argumentsJson.trim().length() == 0
            ? "{}" : argumentsJson;
        String parameters = "{\"name\":" + PluginJson.quote(toolName)
            + ",\"arguments\":" + arguments + "}";
        try {
            String result = transport.request("tools/call", parameters, TIMEOUT_MILLIS);
            String output = PluginJson.field(result, "output");
            if (output.length() == 0) {
                output = result;
            }
            return ToolResult.success(output);
        } catch (IOException error) {
            return ToolResult.failure(error.getMessage());
        }
    }

    /** Maps the stdio child process onto the shared transport contract. */
    private static final class ProcessTransport implements PluginTransport {

        private final PluginProcess process;

        ProcessTransport(PluginProcess value) {
            this.process = value;
        }

        public String request(String method, String paramsJson, long timeoutMillis)
                throws IOException {
            if (process == null) {
                throw new IOException("Plugin process is not running");
            }
            return process.request(method, paramsJson, timeoutMillis);
        }

        public void notify(String method, String paramsJson) throws IOException {
            // why: stdio notifications are unused by tool calls and have no id
        }

        public void cancel(String requestId) {
            if (process != null) {
                process.cancel();
            }
        }

        public boolean isConnected() {
            return process != null && process.isRunning();
        }

        public void close() {
            if (process != null) {
                process.close();
            }
        }
    }
}
