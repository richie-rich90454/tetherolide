package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The Stop button must reflect every transport and report what was unregistered. */
public final class IntegrationsStopWiringTest {

    @Test
    public void stopUsesLiveStateForRemotePluginsToo() throws IOException {
        String view = read("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertTrue(view.contains("state.getPlugins().isRunning(manifest.getId())"),
            "Stop must consult process and transport state, not only the process map");
        Assertions.assertFalse(
            view.contains("state.getPlugins().getProcess(manifest.getId()) != null"),
            "A remote plugin has no process, so getProcess alone disables Stop");
        Assertions.assertTrue(view.contains("stop.setDisable(!running)"));
    }

    @Test
    public void stopStatusSaysWhatWasUnregistered() throws IOException {
        String view = read("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        Assertions.assertTrue(
            view.contains("the tools it registered were unregistered"),
            "The status must be honest about the tools that were removed");
        Assertions.assertTrue(view.contains("no tools were unregistered"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
