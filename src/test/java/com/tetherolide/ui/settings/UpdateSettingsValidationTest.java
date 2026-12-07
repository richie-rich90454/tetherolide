package com.tetherolide.ui.settings;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Checks the update URL rules shown by the settings view. */
public class UpdateSettingsValidationTest {

    @Test
    public void blankAndSecureUrlsAreAccepted() {
        Assertions.assertNull(SettingsView.validateUpdateUrl(""));
        Assertions.assertNull(SettingsView.validateUpdateUrl("   "));
        Assertions.assertNull(
            SettingsView.validateUpdateUrl("https://example.com/update-manifest.txt"));
        Assertions.assertNull(
            SettingsView.validateUpdateUrl("http://127.0.0.1:8080/update-manifest.txt"));
    }

    @Test
    public void insecureOrCredentialedUrlsAreRejected() {
        Assertions.assertTrue(
            SettingsView.validateUpdateUrl("ftp://example.com/x").contains("https"));
        Assertions.assertTrue(
            SettingsView.validateUpdateUrl("http://example.com/x").contains("https"));
        Assertions.assertTrue(
            SettingsView.validateUpdateUrl("https://user:pass@example.com/x")
                .contains("credentials"));
    }
}
