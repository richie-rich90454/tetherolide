package com.tetherolide.ui.chat;

/** Token accounting for the context panel: one row per source plus the totals. */
final class ContextReport {

    final String[] labels;
    final long[] counts;
    final long prefixTokens;
    final long totalTokens;
    final int droppedMessages;
    final int messageCount;
    final boolean exact;

    ContextReport(String[] labelValues, long[] countValues, long prefixValue,
                  long totalValue, int droppedValue, int messageCountValue,
                  boolean exactValue) {
        this.labels = new String[labelValues.length];
        System.arraycopy(labelValues, 0, this.labels, 0, labelValues.length);
        this.counts = new long[countValues.length];
        System.arraycopy(countValues, 0, this.counts, 0, countValues.length);
        this.prefixTokens = prefixValue;
        this.totalTokens = totalValue;
        this.droppedMessages = droppedValue;
        this.messageCount = messageCountValue;
        this.exact = exactValue;
    }

    int size() {
        return this.labels.length;
    }

    String labelAt(int index) {
        return this.labels[index];
    }

    long countAt(int index) {
        return this.counts[index];
    }

    long getPrefixTokens() {
        return this.prefixTokens;
    }

    long getTotalTokens() {
        return this.totalTokens;
    }

    int getDroppedMessages() {
        return this.droppedMessages;
    }

    int getMessageCount() {
        return this.messageCount;
    }

    boolean isExact() {
        return this.exact;
    }
}
