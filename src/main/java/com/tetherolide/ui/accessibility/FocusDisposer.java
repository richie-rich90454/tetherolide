package com.tetherolide.ui.accessibility;

import javafx.beans.value.ChangeListener;
import javafx.scene.Node;

/** Named handle that unregisters a focus listener so it cannot retain a node. */
public final class FocusDisposer {

    private final Node node;
    private final ChangeListener<Boolean> listener;
    private boolean disposed;

    public FocusDisposer(Node target, ChangeListener<Boolean> registeredListener) {
        this.node = target;
        this.listener = registeredListener;
        this.disposed = false;
    }

    public void dispose() {
        if (!disposed) {
            node.focusedProperty().removeListener(listener);
            disposed = true;
        }
    }

    public boolean isDisposed() {
        return disposed;
    }
}
