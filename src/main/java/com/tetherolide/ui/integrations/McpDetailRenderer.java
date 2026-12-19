package com.tetherolide.ui.integrations;

import com.tetherolide.mcp.McpPromptInfo;
import com.tetherolide.mcp.McpResourceInfo;
import com.tetherolide.mcp.McpResourceTemplateInfo;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.mcp.McpToolInfo;
import com.tetherolide.ui.components.Ui;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Fills the MCP detail panel from a server configuration and its last handshake status. */
final class McpDetailRenderer {

    private McpDetailRenderer() {
    }

    static void render(VBox detail, McpServerConfig config, McpServerStatus current) {
        detail.getChildren().clear();
        if (config == null) {
            detail.getChildren().add(Ui.muted(
                "Select a server to see what its last handshake reported."));
            return;
        }
        Label title = new Label(config.getId() + " (" + config.getTransport() + ")");
        title.getStyleClass().add("list-title");
        detail.getChildren().add(title);
        if (current == null) {
            detail.getChildren().add(Ui.muted(
                "Configured only. No live connection has been attempted in this session."));
            return;
        }
        if (current.isConnected()) {
            detail.getChildren().add(Ui.muted("Verified: connected (protocol "
                + emptyAs(current.getNegotiatedVersion(), "not reported") + ")."));
        } else if (current.getLastError().length() > 0) {
            detail.getChildren().add(Ui.muted(
                "Not connected: " + truncate(current.getLastError(), 300)));
        } else {
            detail.getChildren().add(Ui.muted("Not connected."));
        }
        detail.getChildren().add(Ui.muted("Tools (" + current.getTools().size() + "): "
            + toolNames(current.getTools())));
        detail.getChildren().add(Ui.muted("Resources (" + current.getResources().size()
            + "): " + resourceNames(current.getResources())));
        detail.getChildren().add(Ui.muted("Resource templates ("
            + current.getResourceTemplates().size() + "): "
            + templateNames(current.getResourceTemplates())));
        detail.getChildren().add(Ui.muted("Prompts (" + current.getPrompts().size()
            + "): " + promptNames(current.getPrompts())));
        if (current.getLastNotification().length() > 0) {
            detail.getChildren().add(Ui.muted("Last server notification: "
                + truncate(current.getLastNotification(), 300)));
        }
        detail.getChildren().add(Ui.muted(
            "Status reflects the last handshake; availability can change and is not a guarantee."));
    }

    private static String toolNames(List<McpToolInfo> tools) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < tools.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(tools.get(index).getName());
        }
        if (tools.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String resourceNames(List<McpResourceInfo> resources) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < resources.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(resources.get(index).getUri());
        }
        if (resources.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String templateNames(List<McpResourceTemplateInfo> templates) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < templates.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(templates.get(index).getUriTemplate());
        }
        if (templates.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String promptNames(List<McpPromptInfo> prompts) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < prompts.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(prompts.get(index).getName());
        }
        if (prompts.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String emptyAs(String value, String fallback) {
        return value == null || value.length() == 0 ? fallback : value;
    }

    static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...";
    }
}
