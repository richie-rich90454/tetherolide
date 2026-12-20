package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the Integrations name and the chat-wide send/cancel shortcuts. */
public class MainShellShortcutTest {

    @Test
    public void integrationsIsNamedConsistently() {
        assertEquals("Integrations", MainShell.displayName("Integrations"));
        assertEquals("Chat", MainShell.displayName("Chat"));
        assertEquals("", MainShell.displayName(null));
    }

    @Test
    public void providerDependentViewsAreChatAndModels() {
        assertTrue(MainShell.isProviderDependent("Chat"));
        assertTrue(MainShell.isProviderDependent("Models"));
        assertFalse(MainShell.isProviderDependent("Providers"));
        assertFalse(MainShell.isProviderDependent("Settings"));
    }

    @Test
    public void shortcutsAreInstalledAtTheSceneLevel() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("addEventFilter(KeyEvent.KEY_PRESSED, new ChatShortcutFilter())"));
        assertTrue(source.contains("chatView.handleSendShortcut()"));
        assertTrue(source.contains("chatView.handleCancelShortcut()"));
        assertTrue(source.contains("KeyCombination.keyCombination(\"ctrl+k\")"));
        assertTrue(source.contains("KeyCombination.keyCombination(\"meta+k\")"));
    }

    @Test
    public void newChatShortcutIsStillRegistered() throws IOException {
        String source = read("src/main/java/com/tetherolide/TetherolideApp.java");
        assertTrue(source.contains("keyCombination(\"ctrl+n\")"));
        assertTrue(source.contains("keyCombination(\"meta+n\")"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
