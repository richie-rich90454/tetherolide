package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds requests with a deterministic stable prefix so provider-side prompt caches
 * remain eligible. History is selected newest-first, deduplicated by hash, and cut
 * at a token budget in O(k) time where k is the number of selected messages.
 */
public class ContextBuilder {

    private final TokenizerAdapter adapter;

    public ContextBuilder() {
        this.adapter = new TokenEstimator();
    }

    public ContextBuilder(TokenizerRegistry registry, String modelFamilyHint) {
        this.adapter = registry.adapterFor(modelFamilyHint);
    }

    public TokenizerAdapter adapter() {
        return adapter;
    }

    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, List<ChatMessage> history,
                                 int maxContextTokens) {
        return build(systemInstruction, workspaceInstruction, toolsJson, history,
            maxContextTokens, -1L);
    }

    public ContextSnapshot build(String systemInstruction, String workspaceInstruction,
                                 String toolsJson, List<ChatMessage> history,
                                 int maxContextTokens, long knownPromptTokens) {
        StringBuilder prefixBuilder = new StringBuilder();
        if (systemInstruction != null && systemInstruction.length() > 0) {
            prefixBuilder.append(systemInstruction).append('\n');
        }
        if (workspaceInstruction != null && workspaceInstruction.length() > 0) {
            prefixBuilder.append(workspaceInstruction).append('\n');
        }
        if (toolsJson != null && toolsJson.length() > 0) {
            prefixBuilder.append("TOOLS\n").append(toolsJson).append('\n');
        }
        String prefix = prefixBuilder.toString();
        TokenCount prefixCount = adapter.count(prefix);
        boolean exact = prefixCount.isExact();

        ArrayList<String> selected = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        long used = prefixCount.getCount();
        int dropped = 0;
        if (history != null) {
            for (int index = history.size() - 1; index >= 0; index--) {
                ChatMessage message = history.get(index);
                String text = message.getText();
                if (text == null || text.length() == 0) {
                    continue;
                }
                String signature = message.getRole() + ":" + Integer.toString(text.hashCode());
                if (seen.contains(signature)) {
                    dropped++;
                    continue;
                }
                TokenCount count = adapter.count(text);
                if (used + count.getCount() > maxContextTokens) {
                    dropped++;
                    continue;
                }
                seen.add(signature);
                selected.add(message.getRole() + ": " + text);
                used += count.getCount();
                if (!count.isExact()) {
                    exact = false;
                }
            }
        }
        java.util.Collections.reverse(selected);
        // A provider-reported total is authoritative even when it exceeds the budget.
        if (knownPromptTokens >= 0) {
            used = knownPromptTokens;
            exact = true;
        }
        return new ContextSnapshot(prefix, selected, prefixCount.getCount(), used, dropped, exact);
    }
}
