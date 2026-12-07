package com.tetherolide.context;

import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;

/**
 * Compacts long tool results to a head/tail window with an explicit elision marker
 * that names the original size. Text that already fits the limit is returned
 * unchanged, so short results stay byte-identical.
 *
 * <p>With {@code envelope} enabled every result is additionally wrapped in an
 * {@link UntrustedContent} block carrying its provenance. The default stays
 * disabled so existing callers keep their exact bytes.</p>
 */
public class ToolOutputCompactor {

    private final TokenizerAdapter adapter;
    private final boolean envelope;

    public ToolOutputCompactor(TokenizerAdapter adapter) {
        this(adapter, false);
    }

    public ToolOutputCompactor(TokenizerAdapter adapter, boolean envelopeValue) {
        this.adapter = adapter == null ? new TokenEstimator() : adapter;
        this.envelope = envelopeValue;
    }

    public String compact(String text, int maxTokens) {
        if (text == null || text.length() == 0 || maxTokens <= 0) {
            return text == null ? "" : text;
        }
        TokenCount original = adapter.count(text);
        if (original.getCount() <= maxTokens) {
            return wrap(text);
        }
        String marker = "\n[tool output elided: original " + text.length() + " chars, "
            + original.getCount() + " tokens]\n";
        int markerTokens = (int) adapter.count(marker).getCount();
        int available = maxTokens - markerTokens;
        if (available < 2) {
            // A marker that names the loss is better than silently dropping the result.
            return marker;
        }
        int headBudget = available * 2 / 3;
        int tailBudget = available - headBudget;

        String[] lines = text.split("\n", -1);
        int headEnd = 0;
        int headUsed = 0;
        while (headEnd < lines.length) {
            int lineTokens = (int) adapter.count(lines[headEnd]).getCount();
            if (headUsed + lineTokens > headBudget) {
                break;
            }
            headUsed += lineTokens;
            headEnd++;
        }
        int tailStart = lines.length;
        int tailUsed = 0;
        while (tailStart > headEnd) {
            int lineTokens = (int) adapter.count(lines[tailStart - 1]).getCount();
            if (tailUsed + lineTokens > tailBudget) {
                break;
            }
            tailUsed += lineTokens;
            tailStart--;
        }

        String head = join(lines, 0, headEnd);
        String tail = join(lines, tailStart, lines.length);
        if (head.length() == 0 && tail.length() == 0) {
            int headChars = Math.min(text.length(), Math.max(1, headBudget * 3));
            int tailChars = Math.min(text.length() - headChars, Math.max(1, tailBudget * 3));
            head = text.substring(0, headChars);
            tail = text.substring(text.length() - tailChars);
        }
        return wrap(head + marker + tail);
    }

    /** Wraps text as untrusted tool output when the envelope is enabled. */
    private String wrap(String text) {
        if (!this.envelope || text.length() == 0) {
            return text;
        }
        return new UntrustedContent(text, "tool-output", UntrustedContent.UNTRUSTED,
            Math.max(text.length(), 1)).render();
    }

    private String join(String[] lines, int start, int end) {
        StringBuilder out = new StringBuilder();
        for (int index = start; index < end; index++) {
            if (index > start) {
                out.append('\n');
            }
            out.append(lines[index]);
        }
        return out.toString();
    }
}
