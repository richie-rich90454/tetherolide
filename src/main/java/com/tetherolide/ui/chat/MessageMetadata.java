package com.tetherolide.ui.chat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Per-message metadata shown in a collapsible row: model, timestamp, token counts,
 * latency, and finish reason. Formatting is pure so it is testable without JavaFX.
 */
public final class MessageMetadata {

    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
    private static final String SEPARATOR = " \u00b7 ";

    private final String model;
    private final long timestampMillis;
    private final long promptTokens;
    private final long completionTokens;
    private final long cachedTokens;
    private final long latencyMillis;
    private final String finishReason;

    public MessageMetadata(String modelValue, long timestampMillisValue,
                           long promptTokensValue, long completionTokensValue,
                           long cachedTokensValue, long latencyMillisValue,
                           String finishReasonValue) {
        this.model = modelValue == null ? "" : modelValue;
        this.timestampMillis = timestampMillisValue;
        this.promptTokens = promptTokensValue;
        this.completionTokens = completionTokensValue;
        this.cachedTokens = cachedTokensValue;
        this.latencyMillis = latencyMillisValue;
        this.finishReason = finishReasonValue == null ? "" : finishReasonValue;
    }

    public String getModel() {
        return this.model;
    }

    public long getTimestampMillis() {
        return this.timestampMillis;
    }

    public long getPromptTokens() {
        return this.promptTokens;
    }

    public long getCompletionTokens() {
        return this.completionTokens;
    }

    public long getCachedTokens() {
        return this.cachedTokens;
    }

    public long getLatencyMillis() {
        return this.latencyMillis;
    }

    public String getFinishReason() {
        return this.finishReason;
    }

    public boolean hasUsage() {
        return this.promptTokens > 0 || this.completionTokens > 0 || this.cachedTokens > 0;
    }

    public String format() {
        return format(this.model, this.timestampMillis, this.promptTokens,
            this.completionTokens, this.cachedTokens, this.latencyMillis, this.finishReason);
    }

    /** Joins only the parts that are known; unknown counters are omitted, not shown as 0. */
    public static String format(String model, long timestampMillis, long promptTokens,
                                long completionTokens, long cachedTokens,
                                long latencyMillis, String finishReason) {
        StringBuilder row = new StringBuilder();
        appendPart(row, model);
        if (timestampMillis > 0) {
            appendPart(row, timestamp(timestampMillis));
        }
        if (promptTokens > 0 || completionTokens > 0 || cachedTokens > 0) {
            StringBuilder usage = new StringBuilder();
            usage.append("prompt ").append(promptTokens)
                .append(" / completion ").append(completionTokens);
            if (cachedTokens > 0) {
                usage.append(" / cached ").append(cachedTokens);
            }
            appendPart(row, usage.toString());
        }
        if (latencyMillis > 0) {
            appendPart(row, latency(latencyMillis));
        }
        appendPart(row, finishReason);
        return row.toString();
    }

    public static String timestamp(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIMESTAMP);
    }

    public static String latency(long millis) {
        if (millis < 1000L) {
            return millis + " ms";
        }
        return String.format(Locale.getDefault(), "%.1f s",
            Double.valueOf(millis / 1000.0));
    }

    /** Maps whatever ended the stream to one short word for the metadata row. */
    public static String finishReason(Boolean failed, Boolean truncated, String reported) {
        // why: boxed flags keep the end-of-stream pair to one boolean-typed parameter.
        if (Boolean.TRUE.equals(failed)) {
            return "failed";
        }
        if (Boolean.TRUE.equals(truncated)) {
            return "length (truncated)";
        }
        if (reported == null || reported.trim().length() == 0) {
            return "complete";
        }
        return reported.trim();
    }

    private static void appendPart(StringBuilder row, String part) {
        if (part == null || part.trim().length() == 0) {
            return;
        }
        if (row.length() > 0) {
            row.append(SEPARATOR);
        }
        row.append(part.trim());
    }
}
