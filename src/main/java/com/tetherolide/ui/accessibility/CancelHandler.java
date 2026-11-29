package com.tetherolide.ui.accessibility;

import javafx.event.EventHandler;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** Named handler that cancels the current action with Escape. */
public final class CancelHandler implements EventHandler<KeyEvent> {

    private final Runnable action;

    public CancelHandler(Runnable targetAction) {
        this.action = targetAction;
    }

    @Override
    public void handle(KeyEvent event) {
        if (event.getEventType() != KeyEvent.KEY_PRESSED) {
            return;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            action.run();
        }
    }
}
