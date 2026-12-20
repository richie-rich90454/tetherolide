package com.tetherolide.ui.integrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the empty harness state and the disabled Run action. */
public class HarnessRunPanelEmptyStateTest {

    @Test
    public void runNeedsAnAdapterAndNoActiveRun() {
        assertFalse(HarnessRunPanel.runEnabled(0, false));
        assertFalse(HarnessRunPanel.runEnabled(1, true));
        assertTrue(HarnessRunPanel.runEnabled(1, false));
    }

    @Test
    public void emptyStatePointsAtSettings() {
        assertEquals("Add a harness executable or URL in Settings to run prompts here.",
            HarnessRunPanel.NO_HARNESS_MESSAGE);
    }

    @Test
    public void panelRendersTheEmptyStateAndUpdatesTheButton() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/integrations/HarnessRunPanel.java");
        assertTrue(source.contains("new EmptyState(\"integrations\""));
        assertTrue(source.contains("updateRunButton();"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
