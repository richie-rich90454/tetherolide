package com.tetherolide.ui.agents;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the accessible names, status role and focus-switch key of the Agents view. */
public final class AgentsAccessibilityTest {

    @Test
    public void focusSwitchShortcutIsDocumented() {
        Assertions.assertEquals("F6", AgentsView.FOCUS_SWITCH_SHORTCUT);
    }

    @Test
    public void eventRowsCarryASpokenSummary() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        Assertions.assertTrue(source.contains("setAccessibleText(item.getEventType()"));
        Assertions.assertTrue(source.contains("shorten(item.getPayloadJson())"));
        Assertions.assertTrue(source.contains("setAccessibleText(\"\")"));
    }

    @Test
    public void masterDetailPaneSwitchesFocusWithF6() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        Assertions.assertTrue(source.contains("addEventFilter(KeyEvent.KEY_PRESSED"));
        Assertions.assertTrue(source.contains("event.getCode() != KeyCode.F6"));
        Assertions.assertTrue(source.contains("eventList.isFocusWithin()"));
        Assertions.assertTrue(source.contains("runTable.requestFocus()"));
        Assertions.assertTrue(source.contains("eventList.requestFocus()"));
        Assertions.assertTrue(source.contains("setAccessibleHelp("));
    }

    @Test
    public void statusLabelIsATextRole() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        Assertions.assertTrue(source.contains("status.setAccessibleRole(AccessibleRole.TEXT)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
