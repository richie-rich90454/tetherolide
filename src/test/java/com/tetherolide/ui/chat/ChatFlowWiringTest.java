package com.tetherolide.ui.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the streaming controls and discoverable chat actions. */
public class ChatFlowWiringTest {

    @Test
    public void streamingDisablesSendAndKeepsStopAvailable() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/chat/ChatView.java")), StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("sendButton.setDisable(streaming)"));
        Assertions.assertTrue(source.contains("stopButton.setVisible(streaming)"));
        Assertions.assertTrue(source.contains("new Tooltip(\"Stop the response (Escape)\")"));
        Assertions.assertTrue(source.contains("Ui.setStatus(statusLine, \"Thinking...\")"));
        Assertions.assertTrue(source.contains("private void updateUsageStatus(TokenUsage usage)"));
        Assertions.assertTrue(source.contains("More conversation actions"));
        Assertions.assertTrue(source.contains("Regenerate last answer"));
        Assertions.assertTrue(source.contains("Import conversation (JSON)"));
        Assertions.assertTrue(source.contains("FocusSupport.install(sendButton"));
        Assertions.assertTrue(source.contains("state.getExecutor().submit(task)"));
    }

    @Test
    public void chatToolsUseWorkspaceScopeAndExplicitPermissionChecks() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/chat/ChatView.java")), StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("state.toolsFor(setup.workspace)"));
        Assertions.assertTrue(source.contains("ChatToolRunner.toolSchemas(setup.tools, setup.adapter)"));
        Assertions.assertTrue(source.contains("new ChatApprovalHandler(state, cancelRequested)"));
        Assertions.assertTrue(source.contains("state.getPermissions()"));
        Assertions.assertTrue(source.contains("updateToolAvailability()"));
        Assertions.assertTrue(source.contains("new ToolAwareListener(listener)"));
    }

    @Test
    public void typedToolHistoryIsPersistedAndRestoredIntoProviderMessages() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/chat/ChatView.java")), StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("appendToolCalls(conversationId, calls, assistantText)"));
        Assertions.assertTrue(source.contains("appendToolResult(conversationId, call, content, error)"));
        Assertions.assertTrue(source.contains("ToolMessageContent.toRequestMessage(stored)"));
        Assertions.assertTrue(source.contains("addTypedToolMessage(message, previousUserText"));
    }
}


