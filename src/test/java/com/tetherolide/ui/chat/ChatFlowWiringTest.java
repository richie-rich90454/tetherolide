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
        String source = readChatPackage();
        Assertions.assertTrue(source.contains("sendButton.setDisable(streaming)"));
        Assertions.assertTrue(source.contains("stopButton.setVisible(streaming)"));
        Assertions.assertTrue(source.contains("new Tooltip(\"Stop the response (Escape)\")"));
        Assertions.assertTrue(source.contains("Ui.setStatus(statusLine, \"Thinking...\")"));
        Assertions.assertTrue(source.contains("void updateUsageStatus(TokenUsage usage)"));
        Assertions.assertTrue(source.contains("More conversation actions"));
        Assertions.assertTrue(source.contains("Regenerate last answer"));
        Assertions.assertTrue(source.contains("Import conversation (JSON)"));
        Assertions.assertTrue(source.contains("FocusSupport.install(sendButton"));
        Assertions.assertTrue(source.contains("state.getExecutor().submit(task)"));
    }

    @Test
    public void chatToolsUseWorkspaceScopeAndExplicitPermissionChecks() throws IOException {
        String source = readChatPackage();
        Assertions.assertTrue(source.contains("state.toolsFor(setup.workspace)"));
        Assertions.assertTrue(source.contains("ChatToolRunner.toolSchemas(setup.tools, setup.adapter)"));
        Assertions.assertTrue(source.contains("new ChatApprovalHandler(state, cancelRequested)"));
        Assertions.assertTrue(source.contains("state.getPermissions()"));
        Assertions.assertTrue(source.contains("updateToolAvailability()"));
        Assertions.assertTrue(source.contains("new ToolAwareListener(listener)"));
    }

    @Test
    public void typedToolHistoryIsPersistedAndRestoredIntoProviderMessages() throws IOException {
        String source = readChatPackage();
        Assertions.assertTrue(source.contains("appendToolCalls(conversationId, calls, assistantText)"));
        Assertions.assertTrue(source.contains("appendToolResult(conversationId, call, content, error)"));
        Assertions.assertTrue(source.contains("ToolMessageContent.toRequestMessage(stored)"));
        Assertions.assertTrue(source.contains("addTypedToolMessage(message, previousUserText"));
    }

    /** The chat workspace is split across collaborators, so guards cover the package. */
    private static String readChatPackage() throws IOException {
        StringBuilder text = new StringBuilder();
        java.nio.file.DirectoryStream<java.nio.file.Path> files =
            Files.newDirectoryStream(Paths.get("src/main/java/com/tetherolide/ui/chat"), "*.java");
        try {
            for (java.nio.file.Path file : files) {
                text.append(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))
                    .append('\n');
            }
        } finally {
            files.close();
        }
        return text.toString();
    }
}


