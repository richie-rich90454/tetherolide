package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Source-level guard for the notification bell wiring in the shell. */
class MainShellNotificationsTest {

    @Test
    void shellOwnsACenterAndABell() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("new NotificationCenter()"));
        assertTrue(source.contains("new NotificationBell(notifications)"));
        assertTrue(source.contains("notificationBell.node()"));
    }

    @Test
    void workerFailuresRefreshOnTheJavaFxThread() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("Platform.runLater(new NotificationRefresh())"));
        assertTrue(source.contains("Platform.isFxApplicationThread()"));
        assertTrue(source.contains("postNotification(NotificationSeverity.ERROR, \"Export failed\""));
        assertTrue(source.contains("postNotification(NotificationSeverity.ERROR, \"Import failed\""));
        assertTrue(source.contains("createViewSafely"));
    }

    @Test
    void bellMarksReadAndOffersClear() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/notifications/NotificationBell.java");
        assertTrue(source.contains("center.markAllRead()"));
        assertTrue(source.contains("\"Clear all\""));
        assertTrue(source.contains("setAccessibleHelp"));
        assertTrue(source.contains("FocusSupport.install(button, \"Notifications\")"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
