package com.tetherolide.ui.providers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards responsive stacking, label wiring and first-load state for the Providers view. */
public class ProvidersResponsiveTest {

    @Test
    public void stacksOnlyBelowTheCompactThreshold() {
        Assertions.assertTrue(ProvidersView.stacked(899));
        Assertions.assertFalse(ProvidersView.stacked(900));
        Assertions.assertFalse(ProvidersView.stacked(0));
    }

    @Test
    public void labelsInputsAndShowsAFirstLoadState() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/providers/ProvidersView.java");
        Assertions.assertTrue(source.contains("label.setLabelFor(control)"));
        Assertions.assertTrue(source.contains("setAccessibleText"));
        Assertions.assertTrue(source.contains("Loading provider accounts..."));
        Assertions.assertTrue(source.contains("setDependentBusy(true)"));
        Assertions.assertTrue(source.contains("setDependentBusy(false)"));
        Assertions.assertTrue(source.contains("widthProperty().addListener"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
