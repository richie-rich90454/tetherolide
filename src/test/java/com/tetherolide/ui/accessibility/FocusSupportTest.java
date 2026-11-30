package com.tetherolide.ui.accessibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

/** Tests for accessible names, focus state and listener cleanup. */
class FocusSupportTest {

    @Test
    void installSetsAccessibleTextAndFocusBorder() {
        VBox node = new VBox();
        FocusSupport.install(node, "Send button");
        assertEquals("Send button", node.getAccessibleText());
        assertTrue(node.getStyleClass().contains(FocusSupport.FOCUS_BORDER_STYLE));
    }

    @Test
    void installReturnsDisposerForFocusListener() {
        VBox node = new VBox();
        FocusDisposer disposer = FocusSupport.install(node, "Send button");
        assertNotNull(disposer);
        assertFalse(disposer.isDisposed());
        disposer.dispose();
        assertTrue(disposer.isDisposed());
    }

    @Test
    void listenerTogglesFocusVisibleStyle() {
        VBox node = new VBox();
        FocusVisibilityListener listener = new FocusVisibilityListener(node);
        listener.changed(new SimpleBooleanProperty(), Boolean.FALSE, Boolean.TRUE);
        assertTrue(node.getStyleClass().contains(FocusVisibilityListener.FOCUS_VISIBLE_STYLE));
        listener.changed(new SimpleBooleanProperty(), Boolean.TRUE, Boolean.FALSE);
        assertFalse(node.getStyleClass().contains(FocusVisibilityListener.FOCUS_VISIBLE_STYLE));
    }

    @Test
    void disposerUnregistersListenerOnce() {
        VBox node = new VBox();
        FocusDisposer disposer = FocusSupport.track(node);
        assertNotNull(disposer);
        assertFalse(disposer.isDisposed());
        disposer.dispose();
        assertTrue(disposer.isDisposed());
        disposer.dispose();
        assertTrue(disposer.isDisposed());
    }
}
