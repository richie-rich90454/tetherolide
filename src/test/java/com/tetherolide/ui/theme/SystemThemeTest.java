package com.tetherolide.ui.theme;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Parses OS theme output without spawning real platform processes. */
public final class SystemThemeTest {

    @Test
    public void windowsRegistryValueSelectsLightOnlyWhenSet() {
        Assertions.assertTrue(SystemTheme.parseWindows(
            "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize\r\n"
            + "    AppsUseLightTheme    REG_DWORD    0x1\r\n"));
        Assertions.assertFalse(SystemTheme.parseWindows(
            "    AppsUseLightTheme    REG_DWORD    0x0\r\n"));
        Assertions.assertFalse(SystemTheme.parseWindows("ERROR: not found"));
        Assertions.assertFalse(SystemTheme.parseWindows(null));
    }

    @Test
    public void macAppearanceDefaultsToLightWithoutDarkMarker() {
        Assertions.assertFalse(SystemTheme.parseMac("Dark\n"));
        Assertions.assertTrue(SystemTheme.parseMac(""));
        Assertions.assertTrue(SystemTheme.parseMac(null));
    }

    @Test
    public void linuxColorSchemeRecognizesDarkLightAndDefault() {
        Assertions.assertFalse(SystemTheme.parseLinux("'prefer-dark'\n"));
        Assertions.assertTrue(SystemTheme.parseLinux("'prefer-light'\n"));
        Assertions.assertTrue(SystemTheme.parseLinux("'default'\n"));
        Assertions.assertFalse(SystemTheme.parseLinux("Adwaita-dark"));
        Assertions.assertFalse(SystemTheme.parseLinux(""));
    }
}
