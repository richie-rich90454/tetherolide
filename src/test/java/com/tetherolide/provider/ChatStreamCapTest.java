package com.tetherolide.provider;

import com.tetherolide.ui.chat.ChatStreamListener;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the per-stream output buffer against unbounded delta accumulation. */
public class ChatStreamCapTest {

    private static final int CAP = 256 * 1024;

    @Test
    public void stopsAtTheCapAndReportsTruncation() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback());
        deliver(listener, repeat("a", CAP - 4));
        Assertions.assertFalse(listener.isTruncated());
        deliver(listener, "abcdEFGH");
        Assertions.assertTrue(listener.isTruncated());
        Assertions.assertEquals(CAP, listener.getText().length());
        Assertions.assertTrue(listener.getText().endsWith("abcd"));
        Assertions.assertNotNull(listener.getError());
    }

    @Test
    public void ignoresDeltasAfterTheCap() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback());
        deliver(listener, repeat("x", CAP + 8));
        Assertions.assertEquals(CAP, listener.getText().length());
        deliver(listener, "more");
        Assertions.assertEquals(CAP, listener.getText().length());
        Assertions.assertTrue(listener.isTruncated());
    }

    private void deliver(ChatStreamListener listener, String value) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.DELTA);
        chunk.setText(value);
        try {
            listener.onChunk(chunk);
        } catch (IllegalStateException noFxToolkit) {
            // Unit tests have no FX toolkit; the cap was already applied here.
        }
    }

    private String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }

    private static class NoOpCallback implements Runnable {
        public void run() {
        }
    }
}
