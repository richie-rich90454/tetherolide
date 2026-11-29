package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Local settings. Changes never require a cloud account or telemetry. */
public class SettingsView {

    private final AppState state;
    private final CheckBox lightTheme = new CheckBox("Use light theme");
    private final CheckBox fallback = new CheckBox("Allow transparent model fallback");

    public SettingsView(AppState stateValue) {
        this.state = stateValue;
        lightTheme.setSelected("light".equals(state.getTheme()));
        fallback.setSelected(state.getProviders().isFallbackEnabled());
        lightTheme.setOnAction(new ThemeHandler());
        fallback.setOnAction(new FallbackHandler());
    }

    public Parent root() {
        VBox box = new VBox(10, new Label("Settings"), lightTheme, fallback,
            new Label("Data directory: " + state.getDataDirectory()),
            new Label("No telemetry is collected and no account is required."));
        box.setPadding(new Insets(16));
        return box;
    }

    private class ThemeHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            state.setTheme(lightTheme.isSelected() ? "light" : "dark");
        }
    }

    private class FallbackHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            state.getProviders().setFallbackEnabled(fallback.isSelected());
        }
    }
}
