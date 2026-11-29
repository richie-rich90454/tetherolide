package com.tetherolide.ui.accessibility;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** Platform-aware primary modifier for application keyboard shortcuts. */
public final class Shortcuts {

    /** Primary modifier on Windows and Linux. */
    public static final KeyCode CONTROL = KeyCode.CONTROL;

    /** Primary modifier on macOS. */
    public static final KeyCode META = KeyCode.META;

    /** Primary modifier for the operating system running the application. */
    public static final KeyCode PRIMARY_MODIFIER = primaryModifierFor(currentOsName());

    private Shortcuts() {
    }

    public static boolean isPrimaryDown(KeyEvent event) {
        return isPrimaryDown(event, currentOsName());
    }

    /** Injected OS name keeps platform behavior testable on any machine. */
    public static boolean isPrimaryDown(KeyEvent event, String osName) {
        if (isMacOs(osName)) {
            return event.isMetaDown();
        }
        return event.isControlDown();
    }

    public static String displayName() {
        return displayName(currentOsName());
    }

    public static String displayName(String osName) {
        if (isMacOs(osName)) {
            return "Cmd";
        }
        return "Ctrl";
    }

    public static boolean isMacOs(String osName) {
        if (osName == null) {
            return false;
        }
        return osName.toLowerCase().startsWith("mac");
    }

    private static KeyCode primaryModifierFor(String osName) {
        if (isMacOs(osName)) {
            return META;
        }
        return CONTROL;
    }

    private static String currentOsName() {
        return System.getProperty("os.name", "unknown");
    }
}
