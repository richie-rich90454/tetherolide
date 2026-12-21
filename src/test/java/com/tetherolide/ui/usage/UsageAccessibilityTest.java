package com.tetherolide.ui.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the named controls and status role of the Usage view. */
public final class UsageAccessibilityTest {

    @Test
    public void statusAndToolbarControlsAreNamed() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        Assertions.assertTrue(
            source.contains("usageStatus.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(source.contains("FocusSupport.install(rangeSelector"));
        Assertions.assertTrue(source.contains("FocusSupport.install(exportMenu"));
        Assertions.assertTrue(source.contains("table.setAccessibleText(accessibleText)"));
    }

    @Test
    public void savingTheExportIsOffTheFxThread() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        Assertions.assertTrue(source.contains("state.getExecutor().submit(new WriteExportTask("));
        Assertions.assertTrue(source.contains("Platform.runLater(new ExportFinished("));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
