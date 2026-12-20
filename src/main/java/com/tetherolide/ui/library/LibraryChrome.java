package com.tetherolide.ui.library;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;

/** Responsive sidebar visibility and the search accelerator for the library view. */
final class LibraryChrome {

    private static final KeyCombination SEARCH_SHORTCUT =
        KeyCombination.keyCombination("CTRL+K");
    private static final KeyCombination SEARCH_META_SHORTCUT =
        KeyCombination.keyCombination("META+K");
    private static final int SIDEBAR_BREAKPOINT = 760;

    private final BorderPane root;
    private final TextField queryField;
    private Scene shortcutScene;
    private Runnable previousShortcut;
    private Runnable previousMetaShortcut;
    private final Runnable searchAccelerator = new Runnable() {
        public void run() {
            queryField.requestFocus();
            queryField.selectAll();
        }
    };

    LibraryChrome(BorderPane root, TextField queryField) {
        this.root = root;
        this.queryField = queryField;
    }

    void install() {
        layout(root.getWidth());
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new ShortcutSceneListener());
    }

    private void layout(double width) {
        boolean narrow = width < SIDEBAR_BREAKPOINT;
        Node sidebar = root.getLeft();
        if (sidebar != null) {
            sidebar.setVisible(!narrow);
            sidebar.setManaged(!narrow);
        }
        root.setPadding(narrow ? new Insets(14) : new Insets(18, 22, 20, 22));
    }

    private final class ResponsiveListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> observable,
                            Number oldWidth, Number newWidth) {
            layout(newWidth.doubleValue());
        }
    }

    private final class ShortcutSceneListener implements ChangeListener<Scene> {
        public void changed(ObservableValue<? extends Scene> observable,
                            Scene oldScene, Scene newScene) {
            detachShortcut();
            if (newScene != null) {
                shortcutScene = newScene;
                previousShortcut = newScene.getAccelerators().get(SEARCH_SHORTCUT);
                previousMetaShortcut = newScene.getAccelerators().get(SEARCH_META_SHORTCUT);
                newScene.getAccelerators().put(SEARCH_SHORTCUT, searchAccelerator);
                newScene.getAccelerators().put(SEARCH_META_SHORTCUT, searchAccelerator);
            }
        }

        private void detachShortcut() {
            if (shortcutScene != null) {
                if (shortcutScene.getAccelerators().get(SEARCH_SHORTCUT) == searchAccelerator) {
                    shortcutScene.getAccelerators().remove(SEARCH_SHORTCUT);
                    if (previousShortcut != null) {
                        shortcutScene.getAccelerators().put(SEARCH_SHORTCUT, previousShortcut);
                    }
                }
                if (shortcutScene.getAccelerators().get(SEARCH_META_SHORTCUT)
                        == searchAccelerator) {
                    shortcutScene.getAccelerators().remove(SEARCH_META_SHORTCUT);
                    if (previousMetaShortcut != null) {
                        shortcutScene.getAccelerators().put(SEARCH_META_SHORTCUT,
                            previousMetaShortcut);
                    }
                }
                shortcutScene = null;
                previousShortcut = null;
                previousMetaShortcut = null;
            }
        }
    }
}
