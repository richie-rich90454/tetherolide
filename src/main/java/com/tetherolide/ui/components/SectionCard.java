package com.tetherolide.ui.components;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** A titled surface used to group controls and information. */
public final class SectionCard extends VBox {

    public SectionCard(String title, String hint, Node content) {
        getStyleClass().add("card");
        setSpacing(10);
        setPadding(new Insets(16));
        Label heading = new Label(title);
        heading.getStyleClass().add("card-title");
        getChildren().add(heading);
        if (hint != null && hint.length() > 0) {
            Label description = Ui.muted(hint);
            description.getStyleClass().add("card-hint");
            getChildren().add(description);
        }
        if (content != null) {
            getChildren().add(content);
            VBox.setVgrow(content, Priority.ALWAYS);
        }
    }
}
