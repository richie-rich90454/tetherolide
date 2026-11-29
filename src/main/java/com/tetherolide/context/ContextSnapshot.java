package com.tetherolide.context;

import java.util.List;

/** An immutable context assembly result with a cacheable stable prefix. */
public class ContextSnapshot {

    private final String prefix;
    private final List<String> messages;
    private final long prefixTokens;
    private final long totalTokens;
    private final int droppedMessages;

    public ContextSnapshot(String prefixValue, List<String> messageValues,
                           long prefixTokenValue, long totalTokenValue, int dropped) {
        this.prefix = prefixValue;
        this.messages = messageValues;
        this.prefixTokens = prefixTokenValue;
        this.totalTokens = totalTokenValue;
        this.droppedMessages = dropped;
    }

    public String getPrefix() {
        return prefix;
    }

    public List<String> getMessages() {
        return messages;
    }

    public long getPrefixTokens() {
        return prefixTokens;
    }

    public long getTotalTokens() {
        return totalTokens;
    }

    public int getDroppedMessages() {
        return droppedMessages;
    }
}
