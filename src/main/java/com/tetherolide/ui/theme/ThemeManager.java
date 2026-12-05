package com.tetherolide.ui.theme;

import com.tetherolide.app.AppState;
import java.util.ArrayList;
import java.util.List;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;

/** Applies the persisted application theme consistently to scenes and dialogs. */
public final class ThemeManager {

    private static final String BASE = resource("/styles/app.css");
    private static final String LIGHT = resource("/styles/light.css");
    private static final List<CheckBox> THEME_CONTROLS = new ArrayList<CheckBox>();

    private ThemeManager() {
    }

    public static void install(Scene scene, AppState state) {
        if (scene == null || state == null) {
            return;
        }
        scene.getStylesheets().setAll(BASE);
        if ("light".equals(state.getTheme())) {
            scene.getStylesheets().add(LIGHT);
        }
    }

    public static void setTheme(Scene scene, AppState state, String theme) {
        if (state == null) {
            return;
        }
        String normalized = "light".equals(theme) ? "light" : "dark";
        state.setTheme(normalized);
        if (scene != null) {
            scene.getStylesheets().setAll(BASE);
            if ("light".equals(normalized)) {
                scene.getStylesheets().add(LIGHT);
            }
        }
        for (int index = 0; index < THEME_CONTROLS.size(); index++) {
            CheckBox control = THEME_CONTROLS.get(index);
            if (control != null) {
                control.setSelected("light".equals(normalized));
            }
        }
    }

    public static void toggle(Scene scene, AppState state) {
        boolean light = scene != null && scene.getStylesheets().contains(LIGHT);
        setTheme(scene, state, light ? "dark" : "light");
    }

    public static void bind(CheckBox control, AppState state) {
        if (control == null || state == null) {
            return;
        }
        if (!THEME_CONTROLS.contains(control)) {
            THEME_CONTROLS.add(control);
        }
        control.setSelected("light".equals(state.getTheme()));
        control.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                setTheme(control.getScene(), state, control.isSelected() ? "light" : "dark");
            }
        });
    }

    public static void install(Dialog<?> dialog, AppState state) {
        if (dialog == null) {
            return;
        }
        install(dialog);
        if (state == null) {
            return;
        }
        Parent pane = dialog.getDialogPane();
        if ("light".equals(state.getTheme())) {
            pane.getStylesheets().add(LIGHT);
        }
    }

    public static void install(Dialog<?> dialog) {
        if (dialog == null) {
            return;
        }
        Parent pane = dialog.getDialogPane();
        if (!pane.getStyleClass().contains("root")) {
            pane.getStyleClass().add("root");
        }
        pane.getStylesheets().setAll(BASE);
    }

    private static String resource(String name) {
        java.net.URL value = ThemeManager.class.getResource(name);
        if (value == null) {
            throw new IllegalStateException("Missing stylesheet: " + name);
        }
        return value.toExternalForm();
    }
}
