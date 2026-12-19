package com.tetherolide.ui.library;

import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Responsive sizing, search shortcuts and artwork theming for the library view. */
final class LibraryChrome {

    private static final KeyCombination SEARCH_SHORTCUT =
        KeyCombination.keyCombination("CTRL+K");
    private static final KeyCombination SEARCH_META_SHORTCUT =
        KeyCombination.keyCombination("META+K");

    private final BorderPane root;
    private final VBox rightRail;
    private final MenuButton narrowFilterChoice;
    private final ToggleButton itemsTab;
    private final ToggleButton conversationsTab;
    private final Button newItemButton;
    private final TextField queryField;
    private final HBox searchControl;
    private final ImageView branchImage;
    private final ImageView mountainImage;
    private Scene shortcutScene;
    private Runnable previousShortcut;
    private Runnable previousMetaShortcut;
    private final ListChangeListener<String> themeStylesheetListener =
        new ListChangeListener<String>() {
            public void onChanged(ListChangeListener.Change<? extends String> change) {
                applyArtworkTheme();
            }
        };
    private final Runnable searchAccelerator = new Runnable() {
        public void run() {
            queryField.requestFocus();
            queryField.selectAll();
        }
    };

    LibraryChrome(BorderPane root, VBox rightRail, MenuButton narrowFilterChoice,
                  ToggleButton itemsTab, ToggleButton conversationsTab, Button newItemButton,
                  TextField queryField, HBox searchControl, ImageView branchImage,
                  ImageView mountainImage) {
        this.root = root;
        this.rightRail = rightRail;
        this.narrowFilterChoice = narrowFilterChoice;
        this.itemsTab = itemsTab;
        this.conversationsTab = conversationsTab;
        this.newItemButton = newItemButton;
        this.queryField = queryField;
        this.searchControl = searchControl;
        this.branchImage = branchImage;
        this.mountainImage = mountainImage;
    }

    void install() {
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new ShortcutSceneListener());
    }

    private void applyArtworkTheme() {
        boolean light = false;
        Scene scene = root.getScene();
        if (scene != null) {
            for (String stylesheet : scene.getStylesheets()) {
                if (stylesheet != null && stylesheet.endsWith("/light.css")) {
                    light = true;
                    break;
                }
            }
        }
        ColorAdjust tone = new ColorAdjust(0, -1, light ? 0 : 0.78, 0);
        branchImage.setEffect(tone);
        mountainImage.setEffect(new ColorAdjust(0, -1, light ? 0 : 0.78, 0));
        branchImage.setOpacity(light ? 0.7 : 0.56);
        mountainImage.setOpacity(light ? 0.68 : 0.58);
    }

    private final class ResponsiveListener implements ChangeListener<Number> {
        public void changed(javafx.beans.value.ObservableValue<? extends Number> observable,
                            Number oldWidth, Number newWidth) {
            double width = newWidth.doubleValue();
            boolean compact = width < 1180;
            boolean condensed = width < 680;
            rightRail.setVisible(!compact);
            rightRail.setManaged(!compact);
            boolean narrow = width < 760;
            javafx.scene.Node sidebar = root.getLeft();
            if (sidebar != null) {
                sidebar.setVisible(!narrow);
                sidebar.setManaged(!narrow);
            }
            narrowFilterChoice.setVisible(narrow);
            narrowFilterChoice.setManaged(narrow);
            narrowFilterChoice.setPrefWidth(condensed ? 102 : 136);
            narrowFilterChoice.setMinWidth(condensed ? 102 : 136);
            itemsTab.setMinWidth(76);
            conversationsTab.setMinWidth(112);
            newItemButton.setText(condensed ? "" : "Add");
            newItemButton.setMinWidth(condensed ? 42 : 78);
            queryField.setMinWidth(condensed ? 40 : 90);
            queryField.setPromptText(condensed ? "Search"
                : narrow ? "Search library" : "Search by title, tag, or content");
            searchControl.setMinWidth(condensed ? 145 : 195);
            branchImage.setVisible(width >= 1100);
            branchImage.setManaged(width >= 1100);
            root.setPadding(narrow ? new Insets(14) : new Insets(22, 26, 24, 26));
        }
    }

    private final class ShortcutSceneListener implements ChangeListener<Scene> {
        public void changed(javafx.beans.value.ObservableValue<? extends Scene> observable,
                            Scene oldScene, Scene newScene) {
            detachShortcut();
            if (oldScene != null) {
                oldScene.getStylesheets().removeListener(themeStylesheetListener);
            }
            if (newScene != null) {
                shortcutScene = newScene;
                newScene.getStylesheets().addListener(themeStylesheetListener);
                previousShortcut = newScene.getAccelerators().get(SEARCH_SHORTCUT);
                previousMetaShortcut = newScene.getAccelerators().get(SEARCH_META_SHORTCUT);
                newScene.getAccelerators().put(SEARCH_SHORTCUT, searchAccelerator);
                newScene.getAccelerators().put(SEARCH_META_SHORTCUT, searchAccelerator);
            }
            applyArtworkTheme();
        }

        private void detachShortcut() {
            if (shortcutScene != null) {
                if (shortcutScene.getAccelerators().get(SEARCH_SHORTCUT) == searchAccelerator) {
                    shortcutScene.getAccelerators().remove(SEARCH_SHORTCUT);
                    if (previousShortcut != null) {
                        shortcutScene.getAccelerators().put(SEARCH_SHORTCUT, previousShortcut);
                    }
                }
                if (shortcutScene.getAccelerators().get(SEARCH_META_SHORTCUT) == searchAccelerator) {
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
