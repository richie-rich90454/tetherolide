package com.tetherolide.ui.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards that the shell keeps its cohesive collaborators instead of inlining them. */
class MainShellSplitTest {

    private static final String SHELL = "src/main/java/com/tetherolide/ui/shell/MainShell.java";
    private static final String BASE = "src/main/java/com/tetherolide/ui/shell/";

    @Test
    void shellDelegatesViewsMotionAndDialogs() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("views.create(name)"));
        assertTrue(source.contains("motion.animate("));
        assertTrue(source.contains("motion.loadPreference()"));
        assertTrue(source.contains("dialogs.showInfo("));
        assertTrue(source.contains("dialogs.confirm("));
        assertFalse(source.contains("ANIMATION_MILLIS"));
    }

    @Test
    void collaborationTypesAreSeparateFiles() throws IOException {
        assertTrue(read(BASE + "ShellViewFactory.java").contains("final class ShellViewFactory"));
        assertTrue(read(BASE + "ShellMotion.java").contains("final class ShellMotion"));
        assertTrue(read(BASE + "ShellDialogs.java").contains("final class ShellDialogs"));
    }

    @Test
    void commandDispatchIsSplitIntoNamedHandlerGroups() throws IOException {
        String source = read(SHELL);
        assertTrue(source.contains("runChatCommand(commandId)"));
        assertTrue(source.contains("runViewCommand(commandId)"));
        assertTrue(source.contains("runWindowCommand(commandId)"));
        assertTrue(source.contains("runSystemCommand(commandId)"));
        assertTrue(source.contains("private boolean runViewCommand(String commandId)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
