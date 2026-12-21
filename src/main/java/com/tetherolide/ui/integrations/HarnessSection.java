package com.tetherolide.ui.integrations;

import com.tetherolide.harness.CodexHarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.ui.components.Ui;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Renders built-in tools and one execution adapter in the Integrations view. */
final class HarnessSection {

    private HarnessSection() {
    }

    static VBox nativeTools() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "The built-in Tetherolide harness runs locally and is independent of "
            + "every optional adapter listed below."));
        box.getChildren().add(Ui.muted(
            "Native tools: filesystem, terminal, git and search."));
        return box;
    }

    static VBox detail(HarnessDescriptor descriptor) {
        VBox box = new VBox(8);
        box.getChildren().add(row(descriptor));
        box.getChildren().add(Ui.muted("Capabilities: " + capabilityText(descriptor)));
        box.getChildren().add(Ui.muted(
            "Set the executable path or server URL in Settings to change this adapter."));
        return box;
    }

    private static VBox row(HarnessDescriptor descriptor) {
        Label name = new Label(descriptor.getDisplayName());
        name.getStyleClass().add("list-title");
        HBox badges = new HBox(6);
        Label stateChip = Ui.chip(
            descriptor.isAvailable() ? "Configured" : "Not configured");
        stateChip.getStyleClass().add(descriptor.isAvailable()
            ? "status-success" : "label-muted");
        badges.getChildren().add(stateChip);
        if (descriptor.isExperimental()) {
            Label experimental = new Label("Experimental");
            experimental.getStyleClass().addAll("badge", "badge-experimental");
            badges.getChildren().add(experimental);
        }

        String pinned = isPinned(descriptor) ? " Pinned interface." : "";
        Label detail = Ui.muted(descriptor.isAvailable()
            ? "Version " + descriptor.getVersion()
                + ". Configured locally. Live behavior has not been verified." + pinned
            : "Version " + descriptor.getVersion()
                + ". No executable or URL is set, so this adapter is inactive." + pinned);
        detail.getStyleClass().add("list-subtitle");
        return new VBox(6, new HBox(8, name, Ui.spacer(), badges), detail);
    }

    private static String capabilityText(HarnessDescriptor descriptor) {
        StringBuilder text = new StringBuilder();
        appendCapability(text, "streaming", descriptor.getStreaming());
        appendCapability(text, "tools", descriptor.getTools());
        appendCapability(text, "approvals", descriptor.getApprovals());
        appendCapability(text, "artifacts", descriptor.getArtifacts());
        appendCapability(text, "sessions", descriptor.getSessions());
        appendCapability(text, "model selection", descriptor.getModelSelection());
        appendCapability(text, "structured events", descriptor.getStructuredEvents());
        return text.length() == 0 ? "none reported" : text.toString();
    }

    private static void appendCapability(StringBuilder text, String name, Boolean value) {
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(name).append(": ");
        if (value == null) {
            text.append("unknown");
        } else if (value.booleanValue()) {
            text.append("yes");
        } else {
            text.append("no");
        }
    }

    // Only the Codex interface declares a pinned version in the current registry.
    private static boolean isPinned(HarnessDescriptor descriptor) {
        return CodexHarnessAdapter.PINNED_INTERFACE.equals(descriptor.getVersion());
    }
}
