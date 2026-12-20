package com.tetherolide.ui.palette;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards that palette styling lives in the shell stylesheet and keyboard use is intact. */
class CommandPaletteStylingTest {

    private static final String PALETTE =
        "src/main/java/com/tetherolide/ui/palette/CommandPalette.java";
    private static final String SHELL_CSS =
        "src/main/resources/styles/workspace-shell.css";

    @Test
    void paletteHasNoInlineStyling() throws IOException {
        String source = read(PALETTE);
        assertFalse(source.contains("setStyle("));
        assertTrue(source.contains("palette-result-title"));
        assertTrue(source.contains("palette-result-detail"));
    }

    @Test
    void shellStylesheetOwnsThePaletteRules() throws IOException {
        String css = read(SHELL_CSS);
        assertTrue(css.contains(".palette-panel"));
        assertTrue(css.contains(".palette-results"));
        assertTrue(css.contains(".palette-result-title"));
        assertTrue(css.contains(".palette-result-detail"));
    }

    @Test
    void keyboardBehaviorIsPreserved() throws IOException {
        String source = read(PALETTE);
        assertTrue(source.contains("KeyCode.ESCAPE"));
        assertTrue(source.contains("KeyCode.DOWN"));
        assertTrue(source.contains("KeyCode.UP"));
        assertTrue(source.contains("KeyCode.ENTER"));
        assertTrue(source.contains("Shortcuts.isPrimaryDown(event)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
