package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Source-level guard for the desktop menu bar and the retired footer state. */
class MainShellMenuTest {

    @Test
    void menusExposeDesktopSectionsWithMnemonics() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("new Menu(\"_\" + label)"));
        assertTrue(source.contains("setMnemonicParsing(true)"));
        assertTrue(source.contains("menu(\"File\")"));
        assertTrue(source.contains("menu(\"Edit\")"));
        assertTrue(source.contains("menu(\"View\")"));
        assertTrue(source.contains("menu(\"Tools\")"));
        assertTrue(source.contains("menu(\"Window\")"));
        assertTrue(source.contains("menu(\"Help\")"));
    }

    @Test
    void menusOfferRealCommandsAndAccelerators() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("\"New Chat\", \"Shortcut+N\""));
        assertTrue(source.contains("\"Quit\", \"Shortcut+Q\""));
        assertTrue(source.contains("\"Command Palette...\", \"Shortcut+K\""));
        assertTrue(source.contains("\"Refresh View\", \"F5\""));
        assertTrue(source.contains("\"Full Screen\", \"F11\""));
        assertTrue(source.contains("\"Export Data...\""));
        assertTrue(source.contains("\"Import Data...\""));
        assertTrue(source.contains("\"Check for Updates...\""));
        assertTrue(source.contains("\"About Tetherolide\""));
        assertTrue(source.contains("\"Keyboard Shortcuts\""));
    }

    @Test
    void viewMenuCarriesCheckedAndRadioState() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("new Menu(\"Workspaces\")"));
        assertTrue(source.contains("new RadioMenuItem(displayName(route))"));
        assertTrue(source.contains("item.setToggleGroup(routeGroup)"));
        assertTrue(source.contains("new CheckMenuItem(\"Show Navigation Bar\")"));
        assertTrue(source.contains("navigationToggle.setSelected(true)"));
        assertTrue(source.contains(
            "minimize.disableProperty().bind(root.sceneProperty().isNull())"));
    }

    @Test
    void menuUsesTheSystemBarOnlyOnMac() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertTrue(source.contains("menuBar.setUseSystemMenuBar(isMac())"));
        assertTrue(source.contains("toLowerCase().contains(\"mac\")"));
    }

    @Test
    void deadViewFieldAndFooterHookAreGone() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        assertFalse(source.contains("currentView"));
        assertFalse(source.contains("refreshFooter"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
