package com.tetherolide.ui.integrations;

import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginTrustStatus;

/** One selectable row in the Integrations master list: tools, MCP, plugins or harnesses. */
final class IntegrationEntry {

    static final int KIND_NATIVE = 0;
    static final int KIND_MCP = 1;
    static final int KIND_PLUGIN = 2;
    static final int KIND_HARNESS = 3;
    static final int KIND_TRUST = 4;

    private int kind;
    private String key = "";
    private String title = "";
    private String kindLabel = "";
    private String stateText = "";
    private String tone = "label-muted";
    private McpServerConfig mcpConfig;
    private PluginDescriptor plugin;
    private HarnessDescriptor harness;

    private IntegrationEntry() {
    }

    static IntegrationEntry nativeTools() {
        IntegrationEntry entry = new IntegrationEntry();
        entry.kind = KIND_NATIVE;
        entry.key = "native";
        entry.title = "Built-in tools";
        entry.kindLabel = "Native harness";
        entry.stateText = "Built in";
        entry.tone = "status-success";
        return entry;
    }

    static IntegrationEntry trust() {
        IntegrationEntry entry = new IntegrationEntry();
        entry.kind = KIND_TRUST;
        entry.key = "trust";
        entry.title = "Trust & protocols";
        entry.kindLabel = "Execution policy";
        entry.stateText = "Review";
        entry.tone = "label-muted";
        return entry;
    }

    static IntegrationEntry mcp(McpServerConfig config, McpServerStatus status) {
        IntegrationEntry entry = new IntegrationEntry();
        entry.kind = KIND_MCP;
        entry.key = "mcp:" + config.getId();
        entry.title = config.getName().length() > 0 ? config.getName() : config.getId();
        entry.kindLabel = "MCP server \u00b7 " + config.getTransport();
        entry.mcpConfig = config;
        entry.stateText = mcpState(config, status);
        entry.tone = toneFor(entry.stateText);
        return entry;
    }

    static IntegrationEntry plugin(PluginDescriptor descriptor, String stateText) {
        IntegrationEntry entry = new IntegrationEntry();
        entry.kind = KIND_PLUGIN;
        entry.key = "plugin:" + descriptor.getManifest().getId();
        entry.title = descriptor.getManifest().getName();
        entry.kindLabel = "Plugin \u00b7 " + descriptor.getManifest().getTransport();
        entry.plugin = descriptor;
        entry.stateText = stateText;
        entry.tone = toneFor(stateText);
        return entry;
    }

    static IntegrationEntry harness(HarnessDescriptor descriptor) {
        IntegrationEntry entry = new IntegrationEntry();
        entry.kind = KIND_HARNESS;
        entry.key = "harness:" + descriptor.getId();
        entry.title = descriptor.getDisplayName();
        entry.kindLabel = "External harness";
        entry.harness = descriptor;
        entry.stateText = harnessState(descriptor);
        entry.tone = toneFor(entry.stateText);
        return entry;
    }

    int getKind() {
        return kind;
    }

    String getKey() {
        return key;
    }

    String getTitle() {
        return title;
    }

    String getKindLabel() {
        return kindLabel;
    }

    String getStateText() {
        return stateText;
    }

    String getTone() {
        return tone;
    }

    /** Spoken summary for the list cell; empty parts are skipped instead of read as "null". */
    String summary() {
        StringBuilder text = new StringBuilder();
        appendPart(text, title);
        appendPart(text, kindLabel);
        appendPart(text, stateText);
        return text.toString();
    }

    private static void appendPart(StringBuilder text, String part) {
        if (part == null || part.length() == 0) {
            return;
        }
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(part);
    }

    McpServerConfig getMcpConfig() {
        return mcpConfig;
    }

    PluginDescriptor getPlugin() {
        return plugin;
    }

    HarnessDescriptor getHarness() {
        return harness;
    }

    /** Honest state for a server: trust withholds tools, then connection outcome. */
    static String mcpState(McpServerConfig config, McpServerStatus status) {
        if (config == null) {
            // why: every MCP entry carries its configuration; this only guards a bad caller.
            return "Unknown";
        }
        if (!config.isTrusted()) {
            return "Untrusted";
        }
        if (status == null) {
            return "Registered";
        }
        if (status.isConnected()) {
            return "Connected";
        }
        if (status.getLastError() != null && status.getLastError().length() > 0) {
            return "Failed";
        }
        return "Registered";
    }

    static String pluginState(PluginDescriptor descriptor, boolean running) {
        if (running) {
            return "Running";
        }
        PluginTrustStatus trust = descriptor.getTrustStatus();
        if (trust == PluginTrustStatus.SIGNED_UNKNOWN_KEY) {
            return "Untrusted key";
        }
        if (trust == PluginTrustStatus.INVALID_SIGNATURE) {
            return "Invalid signature";
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.UNTRUSTED) {
            return "Untrusted";
        }
        if (!descriptor.isRegistered()) {
            return "Failed";
        }
        return "Registered";
    }

    static String harnessState(HarnessDescriptor descriptor) {
        return descriptor.isAvailable() ? "Configured" : "Not configured";
    }

    /** Maps a state word to the shared success, error or muted text tone. */
    static String toneFor(String stateText) {
        if ("Connected".equals(stateText) || "Running".equals(stateText)
                || "Built in".equals(stateText)) {
            return "status-success";
        }
        if ("Failed".equals(stateText) || "Untrusted".equals(stateText)
                || "Untrusted key".equals(stateText)
                || "Invalid signature".equals(stateText)) {
            return "status-error";
        }
        return "label-muted";
    }
}
