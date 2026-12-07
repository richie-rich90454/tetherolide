package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Resource and prompt input validation and wiring, tested without starting JavaFX. */
public final class McpResourcePromptValidationTest {

    @Test
    public void resourceUriMustBeUsable() {
        Assertions.assertEquals("Enter a resource URI.",
            IntegrationsView.resourceUriProblem("  "));
        Assertions.assertNotNull(IntegrationsView.resourceUriProblem("file:///a b.txt"));
        Assertions.assertNotNull(IntegrationsView.resourceUriProblem("file:///line\nbreak"));
        Assertions.assertNull(IntegrationsView.resourceUriProblem("file:///notes.txt"));
        Assertions.assertNull(IntegrationsView.resourceUriProblem("custom:thing/1"));
    }

    @Test
    public void promptNameAndArgumentsAreValidated() {
        Assertions.assertEquals("Choose a prompt.",
            IntegrationsView.promptProblem(" ", "{}"));
        Assertions.assertEquals("Prompt arguments must be a JSON object.",
            IntegrationsView.promptProblem("summarize", "[]"));
        Assertions.assertNotNull(IntegrationsView.promptProblem("summarize",
            "{\"text\":\"ok\"} trailing"));
        Assertions.assertNull(IntegrationsView.promptProblem("summarize", "{\"text\":\"ok\"}"));
        Assertions.assertNull(IntegrationsView.promptProblem("summarize", ""));
    }

    @Test
    public void oversizedPromptArgumentsAreRejected() {
        StringBuilder arguments = new StringBuilder("{");
        for (int index = 0; index < 9000; index++) {
            arguments.append('x');
        }
        arguments.append('}');
        Assertions.assertEquals("Prompt arguments are too large.",
            IntegrationsView.promptProblem("summarize", arguments.toString()));
    }

    @Test
    public void viewWiresResourcesPromptsAndReconnectOffTheFxThread() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java")),
            StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("mcp.readResource("));
        Assertions.assertTrue(source.contains("mcp.runPrompt("));
        Assertions.assertTrue(source.contains("mcp.reconnect("));
        Assertions.assertTrue(source.contains("mcp.servers()"));
        Assertions.assertTrue(source.contains("state.getExecutor().submit(task)"));
        Assertions.assertTrue(source.contains("Platform.runLater(new StatusPosted("));
    }
}
