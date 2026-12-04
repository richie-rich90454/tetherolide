package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the harness runner and one-click local provider setup. */
public final class IntegrationsWiringTest {

    @Test
    public void harnessPanelExecutesAndCancelsThroughRealAdapter() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/integrations/HarnessRunPanel.java");
        Assertions.assertTrue(source.contains("adapter.createSession("));
        Assertions.assertTrue(source.contains("adapter.submit("));
        Assertions.assertTrue(source.contains("adapter.cancel("));
        Assertions.assertTrue(source.contains("state.getExecutor().submit(new RunTask("));
        Assertions.assertTrue(source.contains("ErrorText.safe("));
        Assertions.assertTrue(source.contains("MAX_OUTPUT_CHARS"));
        Assertions.assertTrue(source.contains("Platform.runLater(new OutputPosted("));
        String view = read("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertTrue(view.contains("new HarnessRunPanel(state).root()"));
    }

    @Test
    public void providersExposeOneClickLocalRuntimes() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/providers/ProvidersView.java");
        Assertions.assertTrue(source.contains("new LocalRuntimeHandler(\"ollama\""));
        Assertions.assertTrue(source.contains("new LocalRuntimeHandler(\"lmstudio\""));
        Assertions.assertTrue(source.contains("new LocalRuntimeHandler(\"localai\""));
        Assertions.assertTrue(source.contains("new LocalRuntimeHandler(\"vllm\""));
        Assertions.assertTrue(source.contains("state.getProviders().discover(id)"));
        Assertions.assertTrue(source.contains("Platform.runLater(new LocalRuntimePosted("));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
