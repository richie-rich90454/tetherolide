package com.tetherolide.ui.components;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** A titled surface used to group controls and information. */
public final class SectionCard extends VBox {
    private final Label titleLabel;

    public SectionCard(String title, String hint, Node content) {
        this(title, hint, content, null);
    }

    public SectionCard(String title, String hint, Node content, Node leadingIcon) {
        getStyleClass().add("card");
        setSpacing(10);
        setPadding(new Insets(16));
        titleLabel = new Label(title);
        titleLabel.getStyleClass().add("card-title");
        if (leadingIcon == null) {
            getChildren().add(titleLabel);
        } else {
            HBox heading = new HBox(9, leadingIcon, titleLabel);
            heading.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            heading.getStyleClass().add("card-heading");
            getChildren().add(heading);
        }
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

    public void setTitle(String title) {
        titleLabel.setText(title);
    }
}
