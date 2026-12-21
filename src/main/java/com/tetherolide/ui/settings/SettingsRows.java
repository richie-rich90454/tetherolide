package com.tetherolide.ui.settings;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Builds the rows of one settings group and records each for the preference search. */
final class SettingsRows {

    private final SettingsGroup group;

    SettingsRows(SettingsGroup groupValue) {
        this.group = groupValue;
    }

    void field(Node labelNode, String labelText, String description, Region control,
               String keywords) {
        row(labelNode, labelText, description, control, "settings-row-field", keywords);
    }

    void toggle(Node labelNode, String labelText, String description, Node control,
                String keywords) {
        row(labelNode, labelText, description, control, "settings-row-toggle", keywords);
    }

    /** A checkbox that carries its own caption, so no separate label is needed. */
    void check(CheckBox control, String description, String keywords) {
        control.getStyleClass().add("settings-row-toggle");
        row(control, control.getText(), description, null, "", keywords);
    }

    void action(Button first, Label status, String keywords) {
        HBox actions = new HBox();
        actions.getStyleClass().add("settings-inline-actions");
        actions.getChildren().add(first);
        actions.getChildren().add(status);
        HBox.setHgrow(status, Priority.ALWAYS);
        block(actions, keywords);
    }

    void action(Button first, Button second, Label status, String keywords) {
        HBox actions = new HBox();
        actions.getStyleClass().add("settings-inline-actions");
        actions.getChildren().add(first);
        actions.getChildren().add(second);
        actions.getChildren().add(status);
        HBox.setHgrow(status, Priority.ALWAYS);
        block(actions, keywords);
    }

    void note(Label status) {
        status.getStyleClass().add("settings-note");
        block(status, "status");
    }

    void note(String text, String keywords) {
        Label note = new Label(text);
        note.getStyleClass().add("settings-note");
        note.getStyleClass().add("label-muted");
        note.setWrapText(true);
        group.rows().getChildren().add(note);
        group.items().add(new PreferenceRow(note, group.name() + " " + text + " " + keywords));
    }

    void path(String labelText, String path, String keywords) {
        TextField field = new TextField(path);
        field.setEditable(false);
        field.getStyleClass().add("text-field");
        field.getStyleClass().add("settings-path");
        field.setAccessibleText(labelText + ": " + path);
        field(SettingsView.fieldLabel(labelText, field), labelText,
            "Read-only; select and copy the full path.", field, keywords);
    }

    void block(Node node, String keywords) {
        group.rows().getChildren().add(node);
        group.items().add(new PreferenceRow(node, group.name() + " " + keywords));
    }

    private void row(Node labelNode, String labelText, String description, Node control,
                     String controlStyle, String keywords) {
        HBox row = new HBox();
        row.getStyleClass().add("settings-row");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        VBox text = new VBox();
        text.getStyleClass().add("settings-row-text");
        text.setMinWidth(0);
        if (!labelNode.getStyleClass().contains("settings-row-label")) {
            labelNode.getStyleClass().add("settings-row-label");
        }
        if (labelNode instanceof Label) {
            ((Label) labelNode).setWrapText(true);
        }
        text.getChildren().add(labelNode);
        if (description != null && description.length() > 0) {
            Label hint = new Label(description);
            hint.getStyleClass().add("settings-row-description");
            hint.setWrapText(true);
            text.getChildren().add(hint);
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        row.getChildren().add(text);
        if (control != null) {
            control.getStyleClass().add(controlStyle);
            row.getChildren().add(control);
        }
        group.rows().getChildren().add(row);
        group.items().add(new PreferenceRow(row,
            group.name() + " " + labelText + " " + (description == null ? "" : description)
                + " " + keywords));
    }
}
