package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards accessible names, error announcement and the focus-switch key of Integrations. */
public final class IntegrationsAccessibilityTest {

    @Test
    public void focusSwitchShortcutIsDocumented() {
        Assertions.assertEquals("F6", IntegrationsView.FOCUS_SWITCH_SHORTCUT);
    }

    @Test
    public void masterDetailPaneSwitchesFocusWithF6() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertTrue(source.contains("workspace.addEventFilter(KeyEvent.KEY_PRESSED"));
        Assertions.assertTrue(source.contains("event.getCode() != KeyCode.F6"));
        Assertions.assertTrue(source.contains("detailScroll.isFocusWithin()"));
        Assertions.assertTrue(source.contains("entryList.requestFocus()"));
        Assertions.assertTrue(source.contains("detailScroll.requestFocus()"));
    }

    @Test
    public void entrySummarySkipsEmptyParts() {
        Assertions.assertEquals("Built-in tools, Native harness, Built in",
            IntegrationEntry.nativeTools().summary());
        Assertions.assertEquals("Trust & protocols, Execution policy, Review",
            IntegrationEntry.trust().summary());
    }

    @Test
    public void dialogErrorsAreAnnouncedAndHelpTheField() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/integrations/McpDialogs.java");
        Assertions.assertTrue(source.contains("setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(
            source.contains("notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT)"));
        Assertions.assertTrue(source.contains("setAccessibleHelp(problem)"));
        Assertions.assertTrue(source.contains("initOwner(view.ownerWindow())"));
    }

    @Test
    public void detailErrorsUseATextRole() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/integrations/IntegrationDetailPane.java");
        Assertions.assertTrue(source.contains("errorLabel.setAccessibleRole(AccessibleRole.TEXT)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
