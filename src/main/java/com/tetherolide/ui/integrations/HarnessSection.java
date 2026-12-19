package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.CodexHarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Renders the configured execution adapters section of the Integrations view. */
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

    static VBox render(AppState state) {
        VBox box = new VBox(8);
        List<HarnessDescriptor> descriptors = state.getHarnesses().descriptors();
        if (descriptors.isEmpty()) {
            box.getChildren().add(new EmptyState("integrations",
                "No external harnesses configured",
                "Set an executable path or server URL in Settings to register one."));
            return box;
        }
        for (int index = 0; index < descriptors.size(); index++) {
            box.getChildren().add(row(descriptors.get(index)));
        }
        return box;
    }

    private static VBox row(HarnessDescriptor descriptor) {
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
    private static boolean isPinned(HarnessDescriptor descriptor) {
        return CodexHarnessAdapter.PINNED_INTERFACE.equals(descriptor.getVersion());
    }
}
