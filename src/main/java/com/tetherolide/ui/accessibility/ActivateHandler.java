package com.tetherolide.ui.accessibility;

import javafx.event.EventHandler;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** Named handler that activates a custom control with Enter or Space. */
public final class ActivateHandler implements EventHandler<KeyEvent> {

    private final Runnable action;

    public ActivateHandler(Runnable targetAction) {
        this.action = targetAction;
    }

    @Override
    public void handle(KeyEvent event) {
        if (event.getEventType() != KeyEvent.KEY_PRESSED) {
            return;
        }
        KeyCode code = event.getCode();
        if (code == KeyCode.ENTER || code == KeyCode.SPACE) {
            event.consume();
            action.run();
        }
    }
}
