package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the flattened detail and harness sections and the chip treatment. */
public final class IntegrationsFlatLayoutTest {

    private static final String CSS =
        "src/main/resources/styles/workspace-integrations.css";

    @Test
    public void listSelectionHasNoLeftAccentBar() throws IOException {
        String css = read(CSS);
        Assertions.assertFalse(css.contains("-fx-border-width: 0 0 0 2"));
        int rule = css.indexOf("#integrations-workspace .list-cell:focused");
        Assertions.assertTrue(rule >= 0, "Focused list cell rule must exist");
        String block = css.substring(rule, css.indexOf('}', rule));
        Assertions.assertTrue(block.contains("-fx-border-width: 0"));
        int selected = css.indexOf("#integrations-workspace .list-cell:selected .list-title");
        Assertions.assertTrue(selected >= 0, "Selected title rule must exist");
        String selectedBlock = css.substring(selected, css.indexOf('}', selected));
        Assertions.assertTrue(selectedBlock.contains("-fx-font-weight: 600"));
    }

    @Test
    public void detailAndHarnessSectionsAreFlat() throws IOException {
        String css = read(CSS);
        int detail = css.indexOf("#integrations-detail");
        Assertions.assertTrue(detail >= 0, "Detail rule must exist");
        String block = css.substring(detail, css.indexOf('}', detail));
        Assertions.assertTrue(block.contains("-fx-border-width: 0"));
        String view = read("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertFalse(view.contains("new SectionCard("));
        Assertions.assertTrue(view.contains("new HarnessRunPanel(state).root()"));
        String harness =
            read("src/main/java/com/tetherolide/ui/integrations/HarnessSection.java");
        Assertions.assertFalse(harness.contains("\"list-card\""));
    }

    @Test
    public void chipsStaySmallAndFlat() throws IOException {
        String css = read(CSS);
        int chip = css.indexOf("#integrations-workspace .chip {");
        Assertions.assertTrue(chip >= 0, "Chip rule must exist");
        String block = css.substring(chip, css.indexOf('}', chip));
        Assertions.assertTrue(block.contains("-fx-background-radius: 2"));
        Assertions.assertTrue(block.contains("-fx-border-radius: 2"));
    }

    @Test
    public void harnessStateIsNotRepeatedInTheStatusLine() throws IOException {
        String panel =
            read("src/main/java/com/tetherolide/ui/integrations/HarnessRunPanel.java");
        Assertions.assertFalse(panel.contains("\"No external harness configured.\""));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
