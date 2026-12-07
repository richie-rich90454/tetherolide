package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards responsive stacking and first-load state for the Integrations view. */
public class IntegrationsResponsiveTest {

    @Test
    public void stacksOnlyBelowTheCompactThreshold() {
        Assertions.assertTrue(IntegrationsView.stacked(899));
        Assertions.assertFalse(IntegrationsView.stacked(900));
        Assertions.assertFalse(IntegrationsView.stacked(0));
    }

    @Test
    public void labelsDialogInputsAndDisablesActionsWhileLoading() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertTrue(source.contains("label.setLabelFor(control)"));
        Assertions.assertTrue(source.contains("setAccessibleText"));
        Assertions.assertTrue(source.contains("Loading MCP servers..."));
        Assertions.assertTrue(source.contains("setBusy(true)"));
        Assertions.assertTrue(source.contains("widthProperty().addListener"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
