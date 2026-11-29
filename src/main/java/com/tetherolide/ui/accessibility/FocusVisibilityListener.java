package com.tetherolide.ui.accessibility;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Named listener that shows the focus border only while a node is focused. */
public final class FocusVisibilityListener implements ChangeListener<Boolean> {

    /** Style class applied while the node owns keyboard focus. */
    public static final String FOCUS_VISIBLE_STYLE = "focus-visible";

    private final Node node;

    public FocusVisibilityListener(Node target) {
        this.node = target;
    }

    @Override
    public void changed(ObservableValue<? extends Boolean> observable, Boolean oldValue, Boolean newValue) {
        if (Boolean.TRUE.equals(newValue)) {
            node.getStyleClass().add(FOCUS_VISIBLE_STYLE);
        } else {
            node.getStyleClass().remove(FOCUS_VISIBLE_STYLE);
        }
    }
}
