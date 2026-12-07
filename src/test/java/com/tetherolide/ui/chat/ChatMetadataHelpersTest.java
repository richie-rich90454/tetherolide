package com.tetherolide.ui.chat;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the collapsible metadata row formatting. */
public class ChatMetadataHelpersTest {

    @Test
    public void unknownPartsAreOmittedInsteadOfShowingZeroes() {
        Assertions.assertEquals("model-a",
            MessageMetadata.format("model-a", 0L, 0L, 0L, 0L, 0L, ""));
        Assertions.assertEquals("",
            MessageMetadata.format("", 0L, 0L, 0L, 0L, 0L, ""));
    }

    @Test
    public void knownPartsAreJoinedInOrder() {
        Assertions.assertEquals("model-a \u00b7 prompt 10 / completion 5 / cached 3 \u00b7 1.5 s \u00b7 stop",
            MessageMetadata.format("model-a", 0L, 10L, 5L, 3L, 1500L, "stop"));
    }

    @Test
    public void usageWithoutCachedTokensOmitsTheCacheCounter() {
        Assertions.assertEquals("prompt 8 / completion 2",
            MessageMetadata.format("", 0L, 8L, 2L, 0L, 0L, ""));
    }

    @Test
    public void latencySwitchesUnitsAtOneSecond() {
        Assertions.assertEquals("500 ms", MessageMetadata.latency(500L));
        Assertions.assertEquals("1.0 s", MessageMetadata.latency(1000L));
        Assertions.assertEquals("2.5 s", MessageMetadata.latency(2500L));
    }

    @Test
    public void finishReasonPrefersFailureAndTruncation() {
        Assertions.assertEquals("failed",
            MessageMetadata.finishReason(true, false, "stop"));
        Assertions.assertEquals("length (truncated)",
            MessageMetadata.finishReason(false, true, "stop"));
        Assertions.assertEquals("complete",
            MessageMetadata.finishReason(false, false, ""));
        Assertions.assertEquals("stop",
            MessageMetadata.finishReason(false, false, "  stop  "));
    }

    @Test
    public void timestampIsHumanReadable() {
        Assertions.assertTrue(MessageMetadata.timestamp(0L).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }

    @Test
    public void instanceFormatMatchesStaticFormat() {
        MessageMetadata meta = new MessageMetadata("m", 0L, 1L, 2L, 0L, 300L, "stop");
        Assertions.assertTrue(meta.hasUsage());
        Assertions.assertEquals("m \u00b7 prompt 1 / completion 2 \u00b7 300 ms \u00b7 stop",
            meta.format());
        Assertions.assertFalse(new MessageMetadata("", 0L, 0L, 0L, 0L, 0L, "").hasUsage());
    }
}
