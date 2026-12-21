package com.tetherolide.ui.integrations;

import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginManifest;
import com.tetherolide.ui.components.Ui;
import java.util.List;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Renders the detail half of the Integrations master-detail layout. */
final class IntegrationDetailPane {

    private final IntegrationsView view;

    IntegrationDetailPane(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    void render(VBox host, IntegrationEntry entry) {
        host.getChildren().clear();
        if (entry == null) {
            host.getChildren().add(Ui.muted(view.emptyDetailText()));
            return;
        }
        host.getChildren().add(header(entry));
        String error = view.entryError(entry);
        if (error.length() > 0) {
            Label errorLabel = Ui.status(error);
            errorLabel.getStyleClass().add("status-error");
            errorLabel.setAccessibleRole(AccessibleRole.TEXT);
            errorLabel.setWrapText(true);
            host.getChildren().add(errorLabel);
        }
        int kind = entry.getKind();
        if (kind == IntegrationEntry.KIND_MCP) {
            renderMcp(host, entry);
        } else if (kind == IntegrationEntry.KIND_PLUGIN) {
            renderPlugin(host, entry);
        } else if (kind == IntegrationEntry.KIND_HARNESS) {
            renderHarness(host, entry.getHarness());
        } else if (kind == IntegrationEntry.KIND_NATIVE) {
            host.getChildren().add(HarnessSection.nativeTools());
        } else {
            host.getChildren().add(TrustContent.render());
        }
    }

    private VBox header(IntegrationEntry entry) {
        Label title = new Label(entry.getTitle());
        title.getStyleClass().add("list-title");
        Label stateLabel = new Label(entry.getStateText());
        stateLabel.getStyleClass().addAll("chip", entry.getTone());
        HBox row = new HBox(8, title, Ui.spacer(), stateLabel);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Label kind = new Label(entry.getKindLabel());
        kind.getStyleClass().add("list-subtitle");
        return new VBox(3, row, kind);
    }

    private void renderMcp(VBox host, IntegrationEntry entry) {
        McpServerConfig config = entry.getMcpConfig();
        host.getChildren().add(configuration(config));
        VBox handshake = new VBox(6);
        McpDetailRenderer.render(handshake, config, view.selectedStatus());
        host.getChildren().add(handshake);
    }

    private VBox configuration(McpServerConfig config) {
        VBox box = new VBox(4);
        box.getChildren().add(Ui.heading("Configuration"));
        box.getChildren().add(definition("Id", config.getId()));
        box.getChildren().add(definition("Transport", config.getTransport()));
        if ("stdio".equals(config.getTransport())) {
            box.getChildren().add(definition("Command", config.getCommand()));
            box.getChildren().add(definition("Arguments", config.getArguments()));
        } else {
            box.getChildren().add(definition("Endpoint", config.getEndpoint()));
            box.getChildren().add(definition("Token reference", config.getTokenReference()));
        }
        box.getChildren().add(definition("Trusted", config.isTrusted()
            ? "Yes, tools may run" : "No, tools are withheld"));
        return box;
    }

    private HBox definition(String name, String value) {
        Label key = new Label(name);
        key.getStyleClass().add("list-subtitle");
        Label text = Ui.muted(emptyAs(value, "not set"));
        text.getStyleClass().add("monospace");
        HBox row = new HBox(8, key, text);
        row.setAlignment(javafx.geometry.Pos.TOP_LEFT);
        return row;
    }

    private void renderPlugin(VBox host, IntegrationEntry entry) {
        PluginDescriptor descriptor = entry.getPlugin();
        PluginManifest manifest = descriptor.getManifest();
        boolean allowUnsigned = view.state.getPlugins().isAllowUnsigned();
        host.getChildren().add(Ui.heading("Trust"));
        Label trust = new Label(TrustContent.status(descriptor, allowUnsigned));
        trust.getStyleClass().add(TrustContent.tone(descriptor, allowUnsigned));
        trust.setWrapText(true);
        host.getChildren().add(trust);
        Label key = Ui.muted(TrustContent.keyId(manifest));
        key.getStyleClass().add("monospace");
        host.getChildren().add(key);
        String warning = descriptor.getTrustWarning();
        if (warning.length() > 0) {
            Label warningLabel = new Label("Warning: " + warning);
            warningLabel.getStyleClass().add("status-error");
            warningLabel.setWrapText(true);
            host.getChildren().add(warningLabel);
        }
        String reason = descriptor.getReason();
        if (reason.length() > 0) {
            Label reasonLabel = new Label(reason);
            reasonLabel.getStyleClass().add("status-error");
            reasonLabel.setWrapText(true);
            host.getChildren().add(reasonLabel);
        }
        host.getChildren().add(Ui.heading("Details"));
        host.getChildren().add(definition("Version", manifest.getVersion()));
        host.getChildren().add(definition("Transport", manifest.getTransport()));
        host.getChildren().add(definition("Publisher", manifest.getPublisher()));
        host.getChildren().add(definition("Tools", toolNames(descriptor.getToolNames())));
        host.getChildren().add(Ui.heading("Actions"));
        host.getChildren().add(view.pluginPanel.actions(descriptor));
    }

    private void renderHarness(VBox host, HarnessDescriptor descriptor) {
        host.getChildren().add(HarnessSection.detail(descriptor));
    }

    private static String toolNames(List<String> names) {
        if (names.isEmpty()) {
            return "none registered";
        }
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < names.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(names.get(index));
        }
        return text.toString();
    }

    private static String emptyAs(String value, String fallback) {
        return value == null || value.length() == 0 ? fallback : value;
    }
}
