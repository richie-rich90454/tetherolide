package com.tetherolide.plugin;

import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;

/** Exposes one declared plugin tool through the native tool contract. */
public final class PluginToolAdapter implements Tool {

    private static final String TOOL_CAPABILITY = "tool:";
    private static final long TIMEOUT_MILLIS = 30000L;

    private final PluginManifest manifest;
    private final PluginProcess process;
    private final String toolName;

    public PluginToolAdapter(PluginManifest manifestValue, PluginProcess processValue,
            String toolNameValue) {
        this.manifest = manifestValue;
        this.process = processValue;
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
        if (process == null || !process.isRunning()) {
            return ToolResult.failure("Plugin process is not running");
        }
        String arguments = argumentsJson == null || argumentsJson.trim().length() == 0
            ? "{}" : argumentsJson;
        String parameters = "{\"name\":" + PluginJson.quote(toolName)
            + ",\"arguments\":" + arguments + "}";
        try {
            String result = process.request("tools/call", parameters, TIMEOUT_MILLIS);
            String output = PluginJson.field(result, "output");
            if (output.length() == 0) {
                output = result;
            }
            return ToolResult.success(output);
        } catch (IOException error) {
            return ToolResult.failure(error.getMessage());
        }
    }
}
