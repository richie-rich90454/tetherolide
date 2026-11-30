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

    /** A one-line status label whose tone can change without replacing the node. */
    public static Label status(String text) {
        Label label = new Label(text == null ? "" : text);
        label.getStyleClass().add("status-line");
        label.setWrapText(true);
        return label;
    }

    /** Shows a neutral status message and clears any previous success or error tone. */
    public static void setStatus(Label label, String text) {
        label.setText(text == null ? "" : text);
        label.getStyleClass().removeAll("status-success", "status-error");
        if (!label.getStyleClass().contains("status-line")) {
            label.getStyleClass().add("status-line");
        }
    }

    /** Shows a completed action in the shared success tone. */
    public static void setStatusSuccess(Label label, String text) {
        setStatus(label, text);
        label.getStyleClass().add("status-success");
    }

    /** Shows a failed action in the shared error tone. */
    public static void setStatusError(Label label, String text) {
        setStatus(label, text);
        label.getStyleClass().add("status-error");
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
