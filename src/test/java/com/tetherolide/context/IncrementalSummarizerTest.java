package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies rolling summary correctness, bounds, protected blocks and checkpoints. */
public class IncrementalSummarizerTest {

    @Test
    public void protectedBlocksAreNeverSummarized() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message("system", "critical system instruction"));
        messages.add(message("workspace", "critical workspace instruction"));
        messages.add(message("tool", "critical tool output"));
        messages.add(message("user", "plain user question"));
        messages.add(message("assistant", "plain assistant answer"));

        String summary = new IncrementalSummarizer().summaryFor(messages, 1000);

        Assertions.assertTrue(summary.contains("plain user question"));
        Assertions.assertTrue(summary.contains("plain assistant answer"));
        Assertions.assertFalse(summary.contains("critical"));
    }

    @Test
    public void summaryIsDeterministicAndBounded() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        for (int index = 0; index < 50; index++) {
            messages.add(message("user", "turn number " + index + " with payload words"));
        }
        IncrementalSummarizer summarizer = new IncrementalSummarizer();
        String first = summarizer.summaryFor(messages, 40);
        String second = summarizer.summaryFor(messages, 40);

        Assertions.assertEquals(first, second);
        TokenCount count = new TokenEstimator().count(first);
        Assertions.assertTrue(count.getCount() <= 40);
    }

    @Test
    public void incrementalMatchesFullSummaryWhenNoTruncationOccurs() {
        ArrayList<ChatMessage> older = new ArrayList<ChatMessage>();
        older.add(message("user", "first old point"));
        older.add(message("assistant", "second old point"));
        ArrayList<ChatMessage> newer = new ArrayList<ChatMessage>();
        newer.add(message("user", "third new point"));
        newer.add(message("assistant", "fourth new point"));

        IncrementalSummarizer summarizer = new IncrementalSummarizer();
        String baseline = summarizer.summaryFor(older, 1000);
        String merged = summarizer.incremental(baseline, newer);
        ArrayList<ChatMessage> all = new ArrayList<ChatMessage>();
        all.addAll(older);
        all.addAll(newer);
        String full = summarizer.summaryFor(all, 1000);

        Assertions.assertEquals(full, merged);
    }

    @Test
    public void incrementalKeepsNewestTurnWhenCapForcesTruncation() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        for (int index = 0; index < 10; index++) {
            messages.add(message("user", "old turn " + index));
        }
        IncrementalSummarizer summarizer = new IncrementalSummarizer();
        String baseline = summarizer.summaryFor(messages, 8);
        ArrayList<ChatMessage> added = new ArrayList<ChatMessage>();
        added.add(message("user", "brand new turn"));
        String merged = summarizer.incremental(baseline, added);

        Assertions.assertTrue(merged.contains("brand new turn"));
        Assertions.assertFalse(merged.contains("old turn"));
        Assertions.assertTrue(new TokenEstimator().count(merged).getCount() <= 8);
    }

    @Test
    public void checkpointRoundTripRestoresCapAndSummary() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message("user", "checkpointed point"));
        IncrementalSummarizer summarizer = new IncrementalSummarizer();
        String summary = summarizer.summaryFor(messages, 33);
        String checkpoint = summarizer.checkpoint();

        IncrementalSummarizer restored = new IncrementalSummarizer();
        restored.restore(checkpoint);
        Assertions.assertEquals(summary, restored.currentSummary());

        ArrayList<ChatMessage> added = new ArrayList<ChatMessage>();
        added.add(message("user", "after checkpoint"));
        String merged = restored.incremental(restored.currentSummary(), added);
        Assertions.assertTrue(merged.contains("checkpointed point"));
        Assertions.assertTrue(new TokenEstimator().count(merged).getCount() <= 33);
    }

    private static ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setText(text);
        return message;
    }
}
