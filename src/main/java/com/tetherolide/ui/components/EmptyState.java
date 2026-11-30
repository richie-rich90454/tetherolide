package com.tetherolide.ui.components;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Friendly first-run state with a clear next action. */
public final class EmptyState extends VBox {

    public EmptyState(String icon, String title, String message) {
        getStyleClass().add("empty-state");
        setAlignment(Pos.CENTER);
        setSpacing(10);
        Node graphic = AppIcons.create(icon);
        graphic.getStyleClass().add("empty-icon");
        Label heading = new Label(title);
        heading.getStyleClass().add("empty-title");
        Label body = Ui.muted(message);
        body.setMaxWidth(420);
        getChildren().add(graphic);
        getChildren().add(heading);
        getChildren().add(body);
    }
}
