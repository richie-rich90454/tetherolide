package com.tetherolide.ui.accessibility;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javafx.event.EventHandler;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;

/** Tests for named Activate and Cancel key handlers. */
class AccessibleActionsTest {

    @Test
    void activateRunsOnEnterOrSpaceOnly() {
        ClickCounter counter = new ClickCounter();
        EventHandler<KeyEvent> handler = AccessibleActions.activate(counter);
        handler.handle(keyEvent(KeyCode.ENTER));
        handler.handle(keyEvent(KeyCode.SPACE));
        handler.handle(keyEvent(KeyCode.ESCAPE));
        assertEquals(2, counter.count);
    }

    @Test
    void cancelRunsOnEscapeOnly() {
        ClickCounter counter = new ClickCounter();
        EventHandler<KeyEvent> handler = AccessibleActions.cancel(counter);
        handler.handle(keyEvent(KeyCode.ESCAPE));
        handler.handle(keyEvent(KeyCode.ENTER));
        assertEquals(1, counter.count);
    }

    private static KeyEvent keyEvent(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    private static final class ClickCounter implements Runnable {
        private int count;

        @Override
        public void run() {
            count++;
        }
    }
}
