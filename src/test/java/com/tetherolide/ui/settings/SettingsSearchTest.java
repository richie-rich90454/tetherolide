package com.tetherolide.ui.settings;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Unit tests for the pure matching rules behind the preference search field. */
class SettingsSearchTest {

    @Test
    void blankQueryMatchesEverything() {
        assertFalse(SettingsSearch.isActive(null));
        assertFalse(SettingsSearch.isActive("   "));
        assertTrue(SettingsSearch.matches(null, "anything"));
        assertTrue(SettingsSearch.matches("  ", null));
    }

    @Test
    void matchingIgnoresCaseAndSurroundingSpace() {
        assertTrue(SettingsSearch.isActive("Theme"));
        assertTrue(SettingsSearch.matches("THEME", "Appearance theme palette"));
        assertTrue(SettingsSearch.matches(" theme ", "Appearance theme palette"));
        assertFalse(SettingsSearch.matches("theme", "Harness executable"));
    }

    @Test
    void everyTermMustMatch() {
        assertTrue(SettingsSearch.matches("theme light", "Theme controls light palette"));
        assertFalse(SettingsSearch.matches("theme light", "Theme controls dark palette"));
        assertTrue(SettingsSearch.matches("model   fallback", "Model routing fallback"));
    }

    @Test
    void missingHaystackNeverMatchesAnActiveQuery() {
        assertFalse(SettingsSearch.matches("update", null));
        assertTrue(SettingsSearch.matches("", null));
    }

    @Test
    void normalizeTrimsAndLowercases() {
        assertTrue("path".equals(SettingsSearch.normalize("  PATH ")));
        assertTrue("".equals(SettingsSearch.normalize(null)));
    }
}
