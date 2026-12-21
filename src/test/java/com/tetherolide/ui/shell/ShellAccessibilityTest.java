package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards keyboard focus, live regions and accessible names in the shell. */
class ShellAccessibilityTest {

    private static final String SHELL =
        "src/main/java/com/tetherolide/ui/shell/MainShell.java";
    private static final String PALETTE =
        "src/main/java/com/tetherolide/ui/palette/CommandPalette.java";
    private static final String BELL =
        "src/main/java/com/tetherolide/ui/notifications/NotificationBell.java";
    private static final String APP = "src/main/java/com/tetherolide/TetherolideApp.java";

    @Test
    void paletteIsItsOwnFocusScopeAndOwnsEscape() throws IOException {
        String shell = read(SHELL);
        String palette = read(PALETTE);
        assertTrue(shell.contains("palette.isOpen()"),
            "The chat shortcut filter must yield while the palette is open");
        assertTrue(palette.contains("TabScopeFilter"));
        assertTrue(palette.contains("AccessibleAttribute.HELP"));
        assertTrue(palette.contains("AccessibleAttribute.TEXT"));
        assertTrue(palette.contains("setAccessibleText"),
            "Palette result cells need an accessible name");
    }

    @Test
    void navigationIsOneTabStopWithArrowKeys() throws IOException {
        String shell = read(SHELL);
        assertTrue(shell.contains("RovingNavigationHandler"));
        assertTrue(shell.contains("setFocusTraversable(child == stop)"));
        assertTrue(shell.contains("KeyCode.LEFT"));
        assertTrue(shell.contains("KeyCode.RIGHT"));
    }

    @Test
    void workspaceChangesHandFocusToTheNewView() throws IOException {
        String shell = read(SHELL);
        assertTrue(shell.contains("focusFirstControl(view)"));
        assertTrue(shell.contains("Platform.runLater(new FocusTask(target))"));
    }

    @Test
    void overflowTriggerKeepsItsAccessibleNameCurrent() throws IOException {
        String shell = read(SHELL);
        assertTrue(shell.contains(
            "moreMenu.setAccessibleText(displayName(route) + \" workspace, in More\")"));
        assertTrue(shell.contains("moreMenu.setAccessibleText(\"More workspaces\")"));
    }

    @Test
    void notificationsAnnounceTheirCountAndEntries() throws IOException {
        String bell = read(BELL);
        assertTrue(bell.contains("button.notifyAccessibleAttributeChanged"));
        assertTrue(bell.contains("box.setAccessibleText"));
    }

    @Test
    void startupDialogsFollowTheKnownTheme() throws IOException {
        String app = read(APP);
        assertTrue(app.contains("ThemeManager.install(dialog, startupTheme())"));
        assertTrue(app.contains("ThemeManager.install(alert, startupTheme())"));
        assertTrue(app.contains("prompt.setLabelFor(field)"));
        assertTrue(app.contains("field.setAccessibleText(\"Database passphrase\")"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
