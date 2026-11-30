package com.tetherolide.ui.components;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** Consistent heading for every secondary environment. */
public final class PageHeader extends VBox {

    public PageHeader(String title, String subtitle, Node actions) {
        getStyleClass().add("page-header");
        setSpacing(4);
        setPadding(new Insets(0, 0, 16, 0));
        javafx.scene.control.Label heading = new javafx.scene.control.Label(title);
        heading.getStyleClass().add("page-title");
        javafx.scene.control.Label description = Ui.muted(subtitle);
        description.getStyleClass().add("page-subtitle");
        getChildren().add(heading);
        getChildren().add(description);
        if (actions != null) {
            getChildren().add(actions);
        }
    }
}
