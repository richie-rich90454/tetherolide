package com.tetherolide.ui.notifications;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the bell as a quiet icon control with a dedicated unread badge. */
class NotificationBellSourceTest {

    private static final String BELL =
        "src/main/java/com/tetherolide/ui/notifications/NotificationBell.java";

    @Test
    void bellUsesTheIconControlAndItsOwnBadge() throws IOException {
        String source = read(BELL);
        assertTrue(source.contains("button.getStyleClass().add(\"icon-button\")"));
        assertTrue(source.contains("badge.getStyleClass().add(\"notification-badge\")"));
        assertFalse(source.contains("button.getStyleClass().add(\"nav-button\")"));
        assertFalse(source.contains("badge.getStyleClass().add(\"badge\")"));
    }

    @Test
    void badgeStaysAccessibleAndBounded() throws IOException {
        String source = read(BELL);
        assertTrue(source.contains("setAccessibleHelp"));
        assertTrue(source.contains("FocusSupport.install(button, \"Notifications\")"));
        assertTrue(source.contains("unread > 99 ? \"99+\""));
        assertTrue(source.contains("badge.setManaged(hasUnread)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
