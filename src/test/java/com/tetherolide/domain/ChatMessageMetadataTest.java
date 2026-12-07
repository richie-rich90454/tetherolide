package com.tetherolide.domain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Defaults for per-message inference metadata: unknown, not zero-filled guesses. */
public final class ChatMessageMetadataTest {

    @Test
    public void newMessageMetadataIsUnknown() {
        ChatMessage message = new ChatMessage();
        Assertions.assertEquals("", message.getModelId());
        Assertions.assertEquals("", message.getProviderAccountId());
        Assertions.assertEquals(0L, message.getPromptTokens());
        Assertions.assertEquals(0L, message.getCompletionTokens());
        Assertions.assertEquals(0L, message.getCachedTokens());
        Assertions.assertEquals(0L, message.getLatencyMillis());
        Assertions.assertEquals("", message.getFinishReason());
    }

    @Test
    public void settersCarryEveryMetadataField() {
        ChatMessage message = new ChatMessage();
        message.setModelId("model-1");
        message.setProviderAccountId("account-1");
        message.setPromptTokens(11L);
        message.setCompletionTokens(22L);
        message.setCachedTokens(33L);
        message.setLatencyMillis(44L);
        message.setFinishReason("stop");
        Assertions.assertEquals("model-1", message.getModelId());
        Assertions.assertEquals("account-1", message.getProviderAccountId());
        Assertions.assertEquals(11L, message.getPromptTokens());
        Assertions.assertEquals(22L, message.getCompletionTokens());
        Assertions.assertEquals(33L, message.getCachedTokens());
        Assertions.assertEquals(44L, message.getLatencyMillis());
        Assertions.assertEquals("stop", message.getFinishReason());
    }
}
