package com.tetherolide.ui.chat;

import com.tetherolide.provider.InferenceChunk;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards that the output cap never cuts a surrogate pair in half. */
public class ChatStreamSurrogateTest {

    private static final int CAP = 256 * 1024;

    @Test
    public void capDropsAWholePairInsteadOfLeavingAHalf() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback(), new InlineScheduler());
        deliver(listener, repeat("a", CAP - 1));
        Assertions.assertEquals(CAP - 1, listener.consumeNewText().length());

        deliver(listener, "\uD83D\uDE00tail");

        Assertions.assertEquals("", listener.consumeNewText());
        Assertions.assertEquals(CAP - 1, listener.getText().length());
        Assertions.assertTrue(listener.isTruncated());
        Assertions.assertFalse(hasLoneSurrogate(listener.getText()));
    }

    @Test
    public void capKeepsTextBeforeThePairAndStaysExact() {
        ChatStreamListener listener = new ChatStreamListener(new NoOpCallback(), new InlineScheduler());
        deliver(listener, repeat("a", CAP - 2));
        Assertions.assertEquals(CAP - 2, listener.consumeNewText().length());

        deliver(listener, "a\uD83D\uDE00tail");

        Assertions.assertEquals("a", listener.consumeNewText());
        Assertions.assertEquals(CAP - 1, listener.getText().length());
        Assertions.assertTrue(listener.isTruncated());
        Assertions.assertFalse(hasLoneSurrogate(listener.getText()));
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

    private boolean hasLoneSurrogate(String text) {
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= text.length()
                        || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return true;
            }
        }
        return false;
    }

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
