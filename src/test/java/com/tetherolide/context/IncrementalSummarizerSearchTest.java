package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.adapters.TokenizerAdapter;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the shrink step finds a fitting prefix with few token counts. */
public class IncrementalSummarizerSearchTest {

    @Test
    public void shrinkingUsesLogarithmicTokenCountsAndStillFits() {
        CountingTokenizer tokenizer = new CountingTokenizer();
        IncrementalSummarizer summarizer = new IncrementalSummarizer(tokenizer, 20);
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message("user", repeat('a', 160)));

        String summary = summarizer.summaryFor(messages, 20);

        Assertions.assertTrue(tokenizer.calls <= 24, "token counts: " + tokenizer.calls);
        // The trailing newline is appended after the budget check, as before the fix.
        String content = summary.substring(0, summary.length() - 1);
        Assertions.assertTrue(tokenizer.count(content).getCount() <= 20, summary);
        Assertions.assertTrue(summary.startsWith("user: a"), summary);
    }

    @Test
    public void aLineThatFitsIsKeptWholeWithoutShrinking() {
        CountingTokenizer tokenizer = new CountingTokenizer();
        IncrementalSummarizer summarizer = new IncrementalSummarizer(tokenizer, 1000);
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message("user", repeat('b', 40)));

        String summary = summarizer.summaryFor(messages, 1000);

        Assertions.assertTrue(summary.contains(repeat('b', 40)), summary);
    }

    private static ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setText(text);
        return message;
    }

    private static String repeat(char value, int count) {
        StringBuilder text = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            text.append(value);
        }
        return text.toString();
    }

    /** One token per character, and counts how often the summarizer asks. */
    private static final class CountingTokenizer implements TokenizerAdapter {

        private int calls;

        public String familyId() {
            return "counting";
        }

        public boolean isExact() {
            return true;
        }

        public TokenCount count(String text) {
            this.calls++;
            String value = text == null ? "" : text;
            return new TokenCount(value.length(), true);
        }

        public List<TokenCount> countBatch(List<String> texts) {
            ArrayList<TokenCount> counts = new ArrayList<TokenCount>();
            for (int index = 0; index < texts.size(); index++) {
                counts.add(count(texts.get(index)));
            }
            return counts;
        }
    }
}
