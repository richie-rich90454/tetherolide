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
            new Label("ACP transport: stdio JSON-RPC with named adapters"),
            new Label("Codex App Server: experimental, version-pinned adapter"),
            new Label("OpenCode server: documented HTTP adapter"),
            new Label("Claude Code: documented CLI / Agent SDK adapter"),
            new Label("DeepSeek: inference provider through OpenAI-compatible protocol"),
            new Label("Plugins: out-of-process manifests with explicit trust"),
            new Label("External harnesses are optional; the native harness needs none of them."),
            new Label("Workspace: " + state.getWorkspace()));
        box.setPadding(new Insets(16));
        return box;
    }
}
