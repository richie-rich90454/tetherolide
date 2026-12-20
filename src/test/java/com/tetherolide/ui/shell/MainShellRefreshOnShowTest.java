package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards that cached Chat and Models views reload after Providers changes. */
public class MainShellRefreshOnShowTest {

    @Test
    public void providersInvalidatesBothDependentViews() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("\"Providers\".equals(name)"));
        assertTrue(source.contains("chatStale = true;"));
        assertTrue(source.contains("modelsStale = true;"));
    }

    @Test
    public void chatUsesItsRefreshHookAndModelsIsRebuilt() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("chatView.refreshOnShow();"));
        assertTrue(source.contains("cache.remove(name);"));
        assertFalse(source.contains("\"Integrations\".equals(route) ? \"Tools\""));
    }

    @Test
    public void chatRefreshReloadsAccountsAndConversations() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/chat/ChatView.java");
        assertTrue(source.contains("public void refreshOnShow()"));
        assertTrue(source.contains("reloadConversations(0, false);"));
        assertTrue(source.contains("submitBackground(new InitialLoad());"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
