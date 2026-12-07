package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;
import java.util.ArrayList;
import java.util.List;

/**
 * Rolling deterministic summary of conversation history. Protected system, workspace and
 * tool blocks are never folded into the summary; only user and assistant turns are.
 */
public class IncrementalSummarizer {

    private static final int DEFAULT_MAX_TOKENS = 256;
    private static final int ENTRY_MAX_CHARS = 160;

    private final TokenizerAdapter adapter;
    private int maxTokens;
    private String currentSummary;

    public IncrementalSummarizer() {
        this(new TokenEstimator(), DEFAULT_MAX_TOKENS);
    }

    public IncrementalSummarizer(TokenizerAdapter adapter, int maxTokens) {
        this.adapter = adapter == null ? new TokenEstimator() : adapter;
        this.maxTokens = maxTokens > 0 ? maxTokens : DEFAULT_MAX_TOKENS;
        this.currentSummary = "";
    }

    /** Rebuilds a summary from a history window; O(messages) with a bounded result. */
    public String summaryFor(List<ChatMessage> messages, int maxTokens) {
        this.maxTokens = maxTokens > 0 ? maxTokens : DEFAULT_MAX_TOKENS;
        StringBuilder builder = new StringBuilder();
        if (messages != null) {
            for (int index = 0; index < messages.size(); index++) {
                appendEntry(builder, messages.get(index));
            }
        }
        this.currentSummary = fit(builder.toString(), this.maxTokens);
        return this.currentSummary;
    }

    /** Merges only the new turns into an existing summary; O(new messages + cap). */
    public String incremental(String previousSummary, List<ChatMessage> newMessages) {
        StringBuilder builder = new StringBuilder(previousSummary == null ? "" : previousSummary);
        if (builder.length() > 0 && builder.charAt(builder.length() - 1) != '\n') {
            builder.append('\n');
        }
        if (newMessages != null) {
            for (int index = 0; index < newMessages.size(); index++) {
                appendEntry(builder, newMessages.get(index));
            }
        }
        this.currentSummary = fit(builder.toString(), this.maxTokens);
        return this.currentSummary;
    }

    public String currentSummary() {
        return this.currentSummary;
    }

    /** Encodes the cap and summary so restore reproduces the same fit behavior. */
    public String checkpoint() {
        return Integer.toString(this.maxTokens) + "\n" + this.currentSummary;
    }

    public void restore(String checkpoint) {
        if (checkpoint == null || checkpoint.length() == 0) {
            this.maxTokens = DEFAULT_MAX_TOKENS;
            this.currentSummary = "";
            return;
        }
        int separator = checkpoint.indexOf('\n');
        if (separator < 0) {
            this.currentSummary = checkpoint;
            return;
        }
        String head = checkpoint.substring(0, separator);
        try {
            int parsed = Integer.parseInt(head);
            if (parsed > 0) {
                this.maxTokens = parsed;
            }
        } catch (NumberFormatException ignored) {
            // A malformed checkpoint keeps the current cap instead of failing the turn.
        }
        this.currentSummary = checkpoint.substring(separator + 1);
    }

    private void appendEntry(StringBuilder builder, ChatMessage message) {
        if (message == null) {
            return;
        }
        String role = message.getRole();
        // Protected blocks live in the stable prefix and must never be summarized.
        if ("system".equals(role) || "workspace".equals(role) || "tool".equals(role)) {
            return;
        }
        String text = collapse(message.getText());
        if (text.length() == 0) {
            return;
        }
        if (text.length() > ENTRY_MAX_CHARS) {
            text = text.substring(0, ENTRY_MAX_CHARS);
        }
        builder.append(role == null || role.length() == 0 ? "user" : role)
            .append(": ").append(text).append('\n');
    }

    private String collapse(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        boolean pendingSpace = false;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (Character.isWhitespace(current)) {
                if (builder.length() > 0) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    builder.append(' ');
                    pendingSpace = false;
                }
                builder.append(current);
            }
        }
        return builder.toString();
    }

    private String fit(String text, int cap) {
        if (text == null || text.length() == 0 || cap <= 0) {
            return "";
        }
        String[] parts = text.split("\n");
        ArrayList<String> kept = new ArrayList<String>();
        long used = 0;
        // Walk newest-first and stop at the first line that no longer fits.
        for (int index = parts.length - 1; index >= 0; index--) {
            String line = parts[index];
            if (line.length() == 0) {
                continue;
            }
            long count = this.adapter.count(line).getCount();
            if (used + count > cap) {
                break;
            }
            kept.add(line);
            used += count;
        }
        StringBuilder builder = new StringBuilder();
        for (int index = kept.size() - 1; index >= 0; index--) {
            builder.append(kept.get(index)).append('\n');
        }
        int last = parts.length - 1;
        while (last >= 0 && parts[last].length() == 0) {
            last--;
        }
        if (kept.isEmpty() && last >= 0) {
            String newest = parts[last];
            // why: binary search the longest prefix that fits instead of shrinking
            // one character at a time, which costs a token count per character.
            int low = 1;
            int high = newest.length();
            int best = 0;
            while (low <= high) {
                int middle = low + (high - low) / 2;
                if (this.adapter.count(newest.substring(0, middle)).getCount() <= cap) {
                    best = middle;
                    low = middle + 1;
                } else {
                    high = middle - 1;
                }
            }
            if (best > 0) {
                builder.append(newest.substring(0, best)).append('\n');
            }
        }
        return builder.toString();
    }
}
