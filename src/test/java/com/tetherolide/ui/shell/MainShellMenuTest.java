package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Source-level guard for the application menu and the retired footer state. */
class MainShellMenuTest {

    @Test
    void menusExposeFileViewAndHelp() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("new Menu(\"File\")"));
        assertTrue(source.contains("new Menu(\"View\")"));
        assertTrue(source.contains("new Menu(\"Help\")"));
        assertTrue(source.contains("\"New chat\""));
        assertTrue(source.contains("\"Export...\""));
        assertTrue(source.contains("\"Import...\""));
        assertTrue(source.contains("\"Quit\""));
        assertTrue(source.contains("\"About\""));
        assertTrue(source.contains("\"Keyboard shortcuts\""));
    }

    @Test
    void menuUsesTheSystemBarOnlyOnMac() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("menuBar.setUseSystemMenuBar(isMac())"));
        assertTrue(source.contains("toLowerCase().contains(\"mac\")"));
    }

    @Test
    void deadViewFieldIsGoneButTheTestedFooterHookRemains() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertFalse(source.contains("currentView"));
        // UsageRefreshWiringTest still asserts this hook exists; removing it is a
        // separate cleanup that must update that test in the same change.
        assertTrue(source.contains("public void refreshFooter()"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
