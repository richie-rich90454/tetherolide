package com.tetherolide.ui.accessibility;

import javafx.event.EventHandler;
import javafx.scene.input.KeyEvent;

/** Named key handlers for Activate and Cancel on custom controls. */
public final class AccessibleActions {

    private AccessibleActions() {
    }

    public static EventHandler<KeyEvent> activate(Runnable action) {
        return new ActivateHandler(action);
    }

    public static EventHandler<KeyEvent> cancel(Runnable action) {
        return new CancelHandler(action);
    }
}
