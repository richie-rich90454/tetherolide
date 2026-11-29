package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.CodexHarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import java.util.List;

/** Honest status of optional external harness integrations and their contracts. */
public class IntegrationsView {

    private final AppState state;

    public IntegrationsView(AppState stateValue) {
        this.state = stateValue;
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Integrations",
            "Optional harnesses, MCP transport and the plugin trust model", null));
        inner.getChildren().add(new SectionCard("Native harness",
            "Active by default; no external service or account is required.",
            nativeContent()));
        inner.getChildren().add(new SectionCard("External harnesses",
            "Configuration is not verification: a registered adapter is not a live connection.",
            harnessContent()));
        inner.getChildren().add(new SectionCard("Protocols and trust",
            "Know what runs on this machine before enabling anything.", trustContent()));
        Label workspace = new Label("Workspace: " + state.getWorkspace().toString());
        workspace.getStyleClass().add("footer-hint");
        inner.getChildren().add(workspace);

        scroll.setContent(inner);
        return scroll;
    }

    private VBox nativeContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "The built-in Tetherolide harness runs locally and is independent of "
            + "every optional adapter listed below."));
        box.getChildren().add(Ui.muted(
            "Native tools: filesystem, terminal, git and search."));
        return box;
    }

    private VBox harnessContent() {
        VBox box = new VBox(8);
        List<HarnessDescriptor> descriptors = state.getHarnesses().descriptors();
        if (descriptors.isEmpty()) {
            box.getChildren().add(new EmptyState("integrations",
                "No external harnesses configured",
                "Set an executable path or server URL in Settings to register one."));
            return box;
        }
        for (int index = 0; index < descriptors.size(); index++) {
            box.getChildren().add(harnessRow(descriptors.get(index)));
        }
        return box;
    }

    private VBox harnessRow(HarnessDescriptor descriptor) {
        Label name = new Label(descriptor.getDisplayName());
        name.getStyleClass().add("list-title");
        HBox badges = new HBox(6, Ui.chip("v" + descriptor.getVersion()));
        if (descriptor.isExperimental()) {
            Label experimental = new Label("Experimental");
            experimental.getStyleClass().addAll("badge", "badge-experimental");
            badges.getChildren().add(experimental);
        }
        if (isPinned(descriptor)) {
            badges.getChildren().add(Ui.chip("Pinned interface"));
        }
        badges.getChildren().add(Ui.chip(
            descriptor.isAvailable() ? "Configured" : "Not configured"));

        Label detail = Ui.muted(descriptor.isAvailable()
            ? "Configured locally. Live behavior has not been verified."
            : "No executable or URL is set, so this adapter is inactive.");
        detail.getStyleClass().add("list-subtitle");
        VBox row = new VBox(6, new HBox(8, name, Ui.spacer(), badges), detail);
        row.getStyleClass().add("list-card");
        return row;
    }

    // Only the Codex interface declares a pinned version in the current registry.
    private boolean isPinned(HarnessDescriptor descriptor) {
        return CodexHarnessAdapter.PINNED_INTERFACE.equals(descriptor.getVersion());
    }

    private VBox trustContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "MCP servers are local child processes reached over stdio JSON-RPC; "
            + "treat every server as trusted code."));
        box.getChildren().add(Ui.muted(
            "Plugins are trusted code as well. Enable only sources you control or have reviewed."));
        box.getChildren().add(Ui.muted(
            "Codex App Server is experimental and pinned to a specific interface version."));
        box.getChildren().add(Ui.muted(
            "A configured adapter is not a verified live integration; configuration "
            + "and availability are separate facts."));
        return box;
    }
}
