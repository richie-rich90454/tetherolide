package com.tetherolide.ui.accessibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;

/** Tests for platform-aware modifier detection. */
class ShortcutsTest {

    @Test
    void controlIsPrimaryOnWindowsAndLinux() {
        KeyEvent event = keyEvent(KeyCode.ENTER, false, true, false, false);
        assertTrue(Shortcuts.isPrimaryDown(event, "Windows 11"));
        assertTrue(Shortcuts.isPrimaryDown(event, "Linux"));
        assertFalse(Shortcuts.isPrimaryDown(event, "Mac OS X"));
    }

    @Test
    void metaIsPrimaryOnMac() {
        KeyEvent event = keyEvent(KeyCode.ENTER, false, false, false, true);
        assertTrue(Shortcuts.isPrimaryDown(event, "Mac OS X"));
        assertFalse(Shortcuts.isPrimaryDown(event, "Windows 11"));
    }

    @Test
    void plainKeyHasNoPrimaryModifier() {
        KeyEvent event = keyEvent(KeyCode.ENTER, false, false, false, false);
        assertFalse(Shortcuts.isPrimaryDown(event, "Windows 11"));
        assertFalse(Shortcuts.isPrimaryDown(event, "Mac OS X"));
    }

    @Test
    void displayNameFollowsInjectedPlatform() {
        assertEquals("Ctrl", Shortcuts.displayName("Windows 11"));
        assertEquals("Ctrl", Shortcuts.displayName("Linux"));
        assertEquals("Cmd", Shortcuts.displayName("Mac OS X"));
        assertEquals("Ctrl", Shortcuts.displayName(null));
    }

    @Test
    void platformDetectionHandlesCaseAndNull() {
        assertTrue(Shortcuts.isMacOs("macOS 15"));
        assertFalse(Shortcuts.isMacOs("Windows 11"));
        assertFalse(Shortcuts.isMacOs(null));
    }

    @Test
    void primaryModifierConstantMatchesCurrentPlatform() {
        String osName = System.getProperty("os.name", "unknown");
        KeyCode expected = Shortcuts.META;
        if (!Shortcuts.isMacOs(osName)) {
            expected = Shortcuts.CONTROL;
        }
        assertEquals(expected, Shortcuts.PRIMARY_MODIFIER);
    }

    @Test
    void defaultOverloadsUseCurrentPlatform() {
        boolean mac = Shortcuts.isMacOs(System.getProperty("os.name", "unknown"));
        KeyEvent event = keyEvent(KeyCode.N, false, !mac, false, mac);
        assertTrue(Shortcuts.isPrimaryDown(event));
        String expectedName = "Ctrl";
        if (mac) {
            expectedName = "Cmd";
        }
        assertEquals(expectedName, Shortcuts.displayName());
    }

    private static KeyEvent keyEvent(KeyCode code, boolean shiftDown, boolean controlDown,
                                     boolean altDown, boolean metaDown) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code,
            shiftDown, controlDown, altDown, metaDown);
    }
}
