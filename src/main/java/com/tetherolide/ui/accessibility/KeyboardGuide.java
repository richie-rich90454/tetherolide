package com.tetherolide.ui.accessibility;

import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** FXML-free shortcut reference that can be placed in Settings. */
public final class KeyboardGuide {

    private KeyboardGuide() {
    }

    public static VBox build() {
        VBox page = new VBox(8.0);
        page.getStyleClass().add("page");

        VBox card = new VBox(6.0);
        card.getStyleClass().add("card");

        Label title = new Label("Keyboard shortcuts");
        title.getStyleClass().add("card-title");
        card.getChildren().add(title);

        String modifier = Shortcuts.displayName();
        addRow(card, modifier + "+Enter", "Send the current message");
        addRow(card, "Escape", "Cancel the current action");
        addRow(card, modifier + "+1..0", "Switch environment");
        addRow(card, modifier + "+N", "New chat");

        page.getChildren().add(card);
        return page;
    }

    private static void addRow(VBox card, String keys, String description) {
        Label chip = new Label(keys);
        chip.getStyleClass().add("chip");

        Label hint = new Label(description);
        hint.getStyleClass().add("label-muted");

        HBox row = new HBox(10.0, chip, hint);
        row.getStyleClass().add("shortcut-row");
        card.getChildren().add(row);
    }
}
