package com.tetherolide.ui.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guard: reloaded messages must render metadata from the database, not only the session. */
public final class MessageMetadataReloadGuardTest {

    @Test
    public void reloadedMessagesBuildMetadataFromPersistedFields() throws IOException {
        String source = chatViewSource();
        Assertions.assertTrue(source.contains("message.getModelId()"));
        Assertions.assertTrue(source.contains("message.getPromptTokens()"));
        Assertions.assertTrue(source.contains("message.getCompletionTokens()"));
        Assertions.assertTrue(source.contains("message.getCachedTokens()"));
        Assertions.assertTrue(source.contains("message.getLatencyMillis()"));
        Assertions.assertTrue(source.contains("message.getFinishReason()"));
    }

    @Test
    public void completedAnswerPersistsItsMetadata() throws IOException {
        String source = chatViewSource();
        Assertions.assertTrue(source.contains("message.setModelId(this.metadata.getModel())"));
        Assertions.assertTrue(source.contains("message.setProviderAccountId(this.providerAccountId)"));
        Assertions.assertTrue(source.contains("message.setPromptTokens(this.metadata.getPromptTokens())"));
        Assertions.assertTrue(source.contains("message.setCompletionTokens(this.metadata.getCompletionTokens())"));
        Assertions.assertTrue(source.contains("message.setCachedTokens(this.metadata.getCachedTokens())"));
        Assertions.assertTrue(source.contains("message.setLatencyMillis(this.metadata.getLatencyMillis())"));
        Assertions.assertTrue(source.contains("message.setFinishReason(this.metadata.getFinishReason())"));
        Assertions.assertTrue(source.contains(
            "new ConversationRepository(state.getDatabase()).appendMessage(stored)"));
    }

    private static String chatViewSource() throws IOException {
        return new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/chat/ChatView.java")), StandardCharsets.UTF_8);
    }
}
