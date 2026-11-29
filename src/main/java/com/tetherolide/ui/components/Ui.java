package com.tetherolide.ui.components;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** Shared controls so every environment looks and behaves the same. */
public final class Ui {

    private Ui() {
    }

    public static Button button(String text, String style, EventHandler<ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add(style);
        button.setOnAction(handler);
        return button;
    }

    public static Button iconButton(String icon, String tooltipText, String style,
                                    EventHandler<ActionEvent> handler) {
        Button button = new Button("", AppIcons.create(icon));
        button.getStyleClass().add(style);
        button.setTooltip(new Tooltip(tooltipText));
        button.setOnAction(handler);
        return button;
    }

    public static Label chip(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("chip");
        return label;
    }

    public static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("label-muted");
        label.setWrapText(true);
        return label;
    }

    public static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static HBox row(double spacing, Node... children) {
        HBox box = new HBox(spacing);
        box.getChildren().addAll(children);
        return box;
    }
}
