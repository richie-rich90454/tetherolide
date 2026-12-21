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
        applyStylesheets(scene, effectiveTheme(state));
    }

    /** Resolves "system" through the detected OS preference; explicit choices win. */
    public static String effectiveTheme(AppState state) {
        if (state == null) {
            return "dark";
        }
        String stored = state.getTheme();
        if ("light".equals(stored) || "dark".equals(stored)) {
            return stored;
        }
        return SystemTheme.isLight() ? "light" : "dark";
    }

    public static void setTheme(Scene scene, AppState state, String theme) {
        if (state == null) {
            return;
        }
        String normalized;
        if ("system".equals(theme)) {
            normalized = "system";
        } else {
            normalized = "light".equals(theme) ? "light" : "dark";
        }
        state.setTheme(normalized);
        String effective = effectiveTheme(state);
        if (scene != null) {
            applyStylesheets(scene, effective);
        }
        synchronizeThemeControls(state, effective);
    }

    public static void toggle(Scene scene, AppState state) {
        boolean light = scene != null && scene.getStylesheets().contains(LIGHT);
        setTheme(scene, state, light ? "dark" : "light");
    }

    // Each workspace owns one stylesheet so redesigns never contend for app.css.
    private static final String[] WORKSPACE_STYLES = {
        "/styles/workspace-shell.css", "/styles/workspace-chat.css",
        "/styles/workspace-library.css",
        "/styles/workspace-providers.css", "/styles/workspace-integrations.css",
        "/styles/workspace-settings.css", "/styles/workspace-data.css",
        "/styles/workspace-diagnostics.css", "/styles/workspace-models.css",
        "/styles/workspace-usage.css", "/styles/workspace-agents.css"
    };

    private static void applyStylesheets(Scene scene, String theme) {
        ArrayList<String> sheets = new ArrayList<String>();
        sheets.add(BASE);
        if ("light".equals(theme)) {
            sheets.add(LIGHT);
        }
        sheets.addAll(workspaceStyles());
        scene.getStylesheets().setAll(sheets);
    }

    /** Existing workspace stylesheets, in a fixed order; missing ones are skipped. */
    static ArrayList<String> workspaceStyles() {
        ArrayList<String> sheets = new ArrayList<String>();
        for (int index = 0; index < WORKSPACE_STYLES.length; index++) {
            java.net.URL url = ThemeManager.class.getResource(WORKSPACE_STYLES[index]);
            if (url != null) {
                sheets.add(url.toExternalForm());
            }
        }
        return sheets;
    }

    public static void bind(CheckBox control, AppState state) {
        if (control == null || state == null) {
            return;
        }
        registerThemeControl(control, state);
        if (!control.getStyleClass().contains(THEME_CONTROL_CLASS)) {
            control.getStyleClass().add(THEME_CONTROL_CLASS);
        }
        control.setSelected("light".equals(effectiveTheme(state)));
        control.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                setTheme(control.getScene(), state, control.isSelected() ? "light" : "dark");
            }
        });
    }

    /** Binds a control that opts into the operating system's light or dark preference. */
    public static void bindSystemFollow(CheckBox control, AppState state) {
        if (control == null || state == null) {
            return;
        }
        control.setSelected("system".equals(state.getTheme()));
        control.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                setTheme(control.getScene(), state, control.isSelected() ? "system" : "dark");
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
        boolean light = "light".equals(effectiveTheme(state));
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
        install(dialog, state == null ? "dark" : effectiveTheme(state));
    }

    /**
     * Applies a theme by name for dialogs shown before AppState exists
     * (startup errors and the database unlock prompt).
     */
    public static void install(Dialog<?> dialog, String theme) {
        if (dialog == null) {
            return;
        }
        install(dialog);
        Parent pane = dialog.getDialogPane();
        if ("light".equals(theme)) {
            pane.getStylesheets().add(LIGHT);
        }
        pane.getStylesheets().addAll(workspaceStyles());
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
