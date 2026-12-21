package com.tetherolide.ui.models;

import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Master-detail focus helpers, tested without starting JavaFX. */
public final class ModelsFocusHelpersTest {

    @Test
    public void isInsideWalksTheParentChain() {
        VBox outer = new VBox();
        VBox inner = new VBox();
        outer.getChildren().add(inner);
        Assertions.assertTrue(ModelsView.isInside(outer, inner));
        Assertions.assertTrue(ModelsView.isInside(outer, outer));
        Assertions.assertFalse(ModelsView.isInside(inner, outer));
    }

    @Test
    public void firstFocusableIsNullWhenNothingIsFocusable() {
        Assertions.assertNull(ModelsView.firstFocusable(new VBox()));
    }

    @Test
    public void focusSwitchShortcutIsDocumented() {
        Assertions.assertEquals("F6", ModelsView.FOCUS_SWITCH_SHORTCUT);
    }
}
