package com.tetherolide.ui.chat;

import com.tetherolide.provider.InferenceChunk;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards incremental delta consumption and the per-stream output cap. */
public class ChatStreamListenerTest {

    private static final int CAP = 256 * 1024;

    @Test
    public void consumeNewTextReturnsOnlyUnpublishedDeltas() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback(), new InlineScheduler());
        deliver(listener, "hello ");
        Assertions.assertEquals("hello ", listener.consumeNewText());
        Assertions.assertEquals("", listener.consumeNewText());
        deliver(listener, "world");
        Assertions.assertEquals("world", listener.consumeNewText());
        Assertions.assertEquals("hello world", listener.getText());
    }

    @Test
    public void consumedDeltasConcatenateToTheFinalText() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback(), new InlineScheduler());
        StringBuilder seen = new StringBuilder();
        for (int index = 0; index < 500; index++) {
            deliver(listener, "ab");
            seen.append(listener.consumeNewText());
        }
        Assertions.assertEquals(1000, seen.length());
        Assertions.assertEquals(seen.toString(), listener.getText());
    }

    @Test
    public void capIsAppliedAcrossDeltasAndConsumption() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback(), new InlineScheduler());
        deliver(listener, repeat("a", CAP - 2));
        Assertions.assertEquals(CAP - 2, listener.consumeNewText().length());
        deliver(listener, "bcdef");
        Assertions.assertTrue(listener.isTruncated());
        Assertions.assertEquals("bc", listener.consumeNewText());
        Assertions.assertEquals(CAP, listener.getText().length());
        Assertions.assertNotNull(listener.getError());
    }

    private void deliver(ChatStreamListener listener, String value) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.DELTA);
        chunk.setText(value);
        try {
            listener.onChunk(chunk);
        } catch (IllegalStateException noFxToolkit) {
            // Unit tests have no FX toolkit; the append was already applied here.
        }
    }

    private String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }

    /** Runs UI work inline because unit tests start no toolkit. */
    private static class InlineScheduler implements com.tetherolide.ui.UiScheduler {
        public void run(Runnable task) {
            task.run();
        }
    }

    private static class NoOpCallback implements Runnable {
        public void run() {
        }
    }
}

