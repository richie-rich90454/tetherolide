package com.tetherolide.ui.accessibility;

import javafx.scene.Node;

/** Installs accessible names and visible focus state on JavaFX nodes. */
public final class FocusSupport {

    /** Style class marking a node whose focus border should be visible. */
    public static final String FOCUS_BORDER_STYLE = "focus-border";

    private FocusSupport() {
    }

    public static FocusDisposer install(Node node, String accessibleName) {
        node.setAccessibleText(accessibleName);
        if (!node.getStyleClass().contains(FOCUS_BORDER_STYLE)) {
            node.getStyleClass().add(FOCUS_BORDER_STYLE);
        }
        return track(node);
    }

    public static FocusDisposer track(Node node) {
        FocusVisibilityListener listener = new FocusVisibilityListener(node);
        node.focusedProperty().addListener(listener);
        return new FocusDisposer(node, listener);
    }
}
