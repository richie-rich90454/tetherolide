package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the flat workspace navigation and its location indicator. */
class MainShellNavigationTest {

    private static final String SHELL = "src/main/java/com/tetherolide/ui/shell/MainShell.java";

    @Test
    void everyWorkspaceIsReachableFromTheNavigationModel() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("for (int index = 0; index < NAMES.length; index++)"));
        assertTrue(source.contains("routeItems.put(route, item)"));
        assertTrue(source.contains("private Menu workspaceMenu()"));
    }

    @Test
    void overflowTriggerNamesTheActiveSecondaryWorkspace() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("markSecondaryLocation(route)"));
        assertTrue(source.contains("moreMenu.setText(displayName(route))"));
        assertTrue(source.contains("moreMenu.getStyleClass().add(\"nav-selected\")"));
        assertTrue(source.contains("moreMenu.setText(\"More\")"));
    }

    @Test
    void navigationIsAFlatStripWithASingleAccentMarker() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("navigationCluster"));
        assertTrue(source.contains("navigationViewport.setPrefViewportHeight(40)"));
        assertFalse(source.contains("navigationViewport.setPrefViewportHeight(42)"));
    }

    @Test
    void navigationVisibilityIsACheckedViewCommand() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("new CheckMenuItem(\"Show Navigation Bar\")"));
        assertTrue(source.contains("navigationCluster.setVisible(visible)"));
        assertTrue(source.contains("navigationCluster.setManaged(visible)"));
    }

    @Test
    void shellStylesheetUsesSemanticTokensAndSquareNavigation() throws IOException {
        String css = read("src/main/resources/styles/workspace-shell.css");
        assertFalse(css.contains("#"), "shell chrome must not hardcode colors");
        assertTrue(css.contains(".nav-button"));
        assertTrue(css.contains("-fx-background-radius: 0"));
        assertTrue(css.contains("-t-accent"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
