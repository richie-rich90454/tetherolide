package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Honest status of optional external harness integrations and their contracts. */
public class IntegrationsView {

    private final AppState state;

    public IntegrationsView(AppState stateValue) {
        this.state = stateValue;
    }

    public Parent root() {
        VBox box = new VBox(8, new Label("Tools and integrations"),
            new Label("Native Tetherolide harness: active and independent"),
            new Label("Native tools: filesystem, terminal, git, search"),
            new Label("MCP client transport: stdio JSON-RPC"),
            new Label("Registered external harnesses:"));
        java.util.List<com.tetherolide.harness.HarnessDescriptor> descriptors =
            state.getHarnesses().descriptors();
        if (descriptors.isEmpty()) {
            box.getChildren().add(new Label("None configured. Configure executable paths in "
                + "settings to enable optional harnesses."));
        }
        for (int index = 0; index < descriptors.size(); index++) {
            com.tetherolide.harness.HarnessDescriptor descriptor = descriptors.get(index);
            box.getChildren().add(new Label(descriptor.getDisplayName() + " - v"
                + descriptor.getVersion() + (descriptor.isExperimental()
                    ? " - experimental" : "")));
        }
        box.getChildren().add(new Label("Codex App Server is experimental and version-pinned."));
        box.getChildren().add(new Label("External harnesses are optional; the native harness "
            + "needs none of them. A configured adapter is not a verified live integration."));
        box.getChildren().add(new Label("Workspace: " + state.getWorkspace()));
        box.setPadding(new Insets(16));
        return box;
    }
}
