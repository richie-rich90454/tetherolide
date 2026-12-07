package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Source-level guard for the update check palette command and its notification wiring. */
class MainShellUpdatePaletteTest {

    @Test
    void paletteOffersCheckForUpdates() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("\"Check for updates\""));
        assertTrue(source.contains("\"check-updates\""));
        assertTrue(source.contains("\"check-updates\".equals(commandId)"));
    }

    @Test
    void checkRunsOnTheAppExecutorAndReportsThroughTheNotificationCenter() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("state.getExecutor().submit(new CheckForUpdatesTask())"));
        assertTrue(source.contains("state.getUpdates().check()"));
        assertTrue(source.contains("Platform.runLater(new CheckForUpdatesFinished(result))"));
        assertTrue(source.contains("UpdateNotice.title(result)"));
        assertTrue(source.contains("UpdateNotice.detail(result)"));
    }

    @Test
    void noUpdateCheckRunsAtStartupAndNothingIsDownloaded() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertEquals(1, occurrences(source, "state.getUpdates().check()"));
        assertEquals(1, occurrences(source, "new CheckForUpdatesTask()"));
        assertFalse(source.contains("getDownloadUrl()"));
    }

    private static int occurrences(String source, String needle) {
        int count = 0;
        int index = source.indexOf(needle);
        while (index >= 0) {
            count++;
            index = source.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
