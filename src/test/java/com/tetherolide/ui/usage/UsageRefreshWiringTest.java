package com.tetherolide.ui.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the usage refresh action and a focused application header. */
public final class UsageRefreshWiringTest {

    @Test
    public void usageExposesRefreshThroughHeaderButton() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        Assertions.assertTrue(source.contains("public void refresh()"));
        Assertions.assertTrue(source.contains("Ui.button(\"Refresh\", \"ghost-button\","));
        Assertions.assertTrue(source.contains("new RefreshHandler())"));
        Assertions.assertTrue(source.contains("new ToolBar(rangeSelector, refreshButton, exportMenu)"));
        Assertions.assertTrue(source.contains("FocusSupport.install(refreshButton"));
    }

    @Test
    public void shellRefreshesUsageWithoutGlobalOperationalCounters() throws IOException {
        String shell = read("src/main/java/com/tetherolide/ui/shell/MainShell.java");
        Assertions.assertTrue(shell.contains("usageView = new UsageView(state)"));
        Assertions.assertTrue(shell.contains("usageView.refresh()"));
        Assertions.assertFalse(shell.contains("refreshFooter"));
        Assertions.assertFalse(shell.contains("state.getAgents().activeCount()"));
        Assertions.assertFalse(shell.contains("state.getProviders().models("));
        Assertions.assertFalse(shell.contains("sessionChip"));
        Assertions.assertFalse(shell.contains("Active runs:"));
        Assertions.assertFalse(shell.contains("Models:"));
        Assertions.assertFalse(shell.contains("Ui.chip(\"Ready\")"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
