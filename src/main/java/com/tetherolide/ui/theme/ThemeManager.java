package com.tetherolide.ui.theme;

import com.tetherolide.app.AppState;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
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
    private static final String THEME_CONTROL_CLASS = "theme-mode-toggle";
    private static final Map<AppState, List<WeakReference<CheckBox>>> THEME_CONTROLS =
        new WeakHashMap<AppState, List<WeakReference<CheckBox>>>();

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
        synchronizeThemeControls(state, normalized);
    }

    public static void toggle(Scene scene, AppState state) {
        boolean light = scene != null && scene.getStylesheets().contains(LIGHT);
        setTheme(scene, state, light ? "dark" : "light");
    }

    public static void bind(CheckBox control, AppState state) {
        if (control == null || state == null) {
            return;
        }
        registerThemeControl(control, state);
        if (!control.getStyleClass().contains(THEME_CONTROL_CLASS)) {
            control.getStyleClass().add(THEME_CONTROL_CLASS);
        }
        control.setSelected("light".equals(state.getTheme()));
        control.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                setTheme(control.getScene(), state, control.isSelected() ? "light" : "dark");
            }
        });
    }

    private static void registerThemeControl(CheckBox control, AppState state) {
        synchronized (THEME_CONTROLS) {
            List<WeakReference<CheckBox>> controls = THEME_CONTROLS.get(state);
            if (controls == null) {
                controls = new ArrayList<WeakReference<CheckBox>>();
                THEME_CONTROLS.put(state, controls);
            }
            for (Iterator<WeakReference<CheckBox>> iterator = controls.iterator();
                    iterator.hasNext();) {
                CheckBox registered = iterator.next().get();
                if (registered == null) {
                    iterator.remove();
                } else if (registered == control) {
                    return;
                }
            }
            controls.add(new WeakReference<CheckBox>(control));
        }
    }

    private static void synchronizeThemeControls(AppState state, String theme) {
        boolean light = "light".equals(theme);
        synchronized (THEME_CONTROLS) {
            List<WeakReference<CheckBox>> controls = THEME_CONTROLS.get(state);
            if (controls == null) {
                return;
            }
            for (Iterator<WeakReference<CheckBox>> iterator = controls.iterator();
                    iterator.hasNext();) {
                CheckBox control = iterator.next().get();
                if (control == null) {
                    iterator.remove();
                } else {
                    control.setSelected(light);
                }
            }
        }
    }

    /** Returns whether every live theme toggle reflects the persisted application theme. */
    public static boolean areThemeControlsSynchronized(AppState state) {
        if (state == null) {
            return false;
        }
        boolean light = "light".equals(state.getTheme());
        boolean found = false;
        synchronized (THEME_CONTROLS) {
            List<WeakReference<CheckBox>> controls = THEME_CONTROLS.get(state);
            if (controls == null) {
                return false;
            }
            for (Iterator<WeakReference<CheckBox>> iterator = controls.iterator();
                    iterator.hasNext();) {
                CheckBox control = iterator.next().get();
                if (control == null) {
                    iterator.remove();
                } else {
                    found = true;
                    if (control.isSelected() != light) {
                        return false;
                    }
                }
            }
        }
        return found;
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
