package com.tetherolide.ui.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for the harness path and URL validation used before saving. */
class HarnessValidationTest {

    @Test
    void blankValuesAreAccepted() {
        assertNull(SettingsView.validateHarness("", "", "", ""));
        assertNull(SettingsView.validateUrl("   "));
        assertNull(SettingsView.validateExecutable(""));
    }

    @Test
    void urlMustUseHttpOrHttps() {
        assertEquals("must start with http:// or https://",
            SettingsView.validateUrl("ftp://host"));
        assertEquals("must not contain spaces",
            SettingsView.validateUrl("https://host/a b"));
        assertNull(SettingsView.validateUrl("https://host:4096"));
        assertNull(SettingsView.validateUrl("http://localhost"));
    }

    @Test
    void executableMustExist(@TempDir Path directory) throws IOException {
        Path executable = Files.createFile(directory.resolve("tool"));
        assertNull(SettingsView.validateExecutable(executable.toString()));
        String missing = SettingsView.validateExecutable(
            directory.resolve("missing").toString());
        assertTrue(missing.startsWith("does not exist:"));
    }

    @Test
    void harnessReportsTheFirstProblem(@TempDir Path directory) throws IOException {
        Path executable = Files.createFile(directory.resolve("tool"));
        assertEquals("OpenCode URL must start with http:// or https://",
            SettingsView.validateHarness(executable.toString(), "ftp://host", "", ""));
        assertTrue(SettingsView.validateHarness(directory.resolve("missing").toString(),
            "", "", "").startsWith("Codex executable does not exist:"));
    }
}
