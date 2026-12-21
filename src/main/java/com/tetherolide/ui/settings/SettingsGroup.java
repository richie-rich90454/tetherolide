package com.tetherolide.ui.settings;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** One titled settings group with its container and the rows the search filters. */
final class SettingsGroup {

    private final String name;
    private final VBox container;
    private final VBox rows;
    private final List<PreferenceRow> items = new ArrayList<PreferenceRow>();

    private SettingsGroup(String nameValue, VBox containerValue, VBox rowsValue) {
        this.name = nameValue;
        this.container = containerValue;
        this.rows = rowsValue;
    }

    /** Builds the titled container and registers the rows box for later rows. */
    static SettingsGroup create(String name, String hint) {
        VBox container = new VBox();
        container.getStyleClass().add("settings-group");
        Label title = new Label(name);
        title.getStyleClass().add("settings-group-title");
        Label description = new Label(hint);
        description.getStyleClass().add("settings-group-hint");
        description.setWrapText(true);
        VBox rows = new VBox();
        rows.getStyleClass().add("settings-rows");
        container.getChildren().add(title);
        container.getChildren().add(description);
        container.getChildren().add(rows);
        return new SettingsGroup(name, container, rows);
    }

    String name() {
        return name;
    }

    VBox container() {
        return container;
    }

    VBox rows() {
        return rows;
    }

    List<PreferenceRow> items() {
        return items;
    }
}
