package com.tetherolide.context;

import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The stable, cacheable head of a request. Components are canonically ordered and
 * serialized (see {@link CanonicalText}) so identical inputs produce identical
 * bytes. This prefix is never summarized: the summarizer only ever sees
 * conversation history. Application instructions and project context each get
 * their own token budget and are truncated with a visible marker, never dropped
 * silently.
 */
public final class StablePrefix {

    private final String text;
    private final String signature;
    private final Map<String, String> componentSignatures;
    private final List<String> componentNames;

    public StablePrefix(List<ContextComponent> components, TokenizerAdapter adapter,
                        int applicationBudgetTokens, int projectBudgetTokens) {
        TokenizerAdapter counter = adapter == null ? new TokenEstimator() : adapter;
        ArrayList<ContextComponent> ordered = new ArrayList<ContextComponent>();
        if (components != null) {
            for (int index = 0; index < components.size(); index++) {
                ContextComponent component = components.get(index);
                if (component != null && !component.isEmpty()) {
                    ordered.add(component);
                }
            }
        }
        Collections.sort(ordered, new ComponentOrderComparator());
        ArrayList<ContextComponent> merged = mergeByKind(ordered);

        TreeMap<String, String> signatures = new TreeMap<String, String>();
        ArrayList<String> names = new ArrayList<String>();
        StringBuilder rendered = new StringBuilder();
        StringBuilder signatureInput = new StringBuilder();
        for (int index = 0; index < merged.size(); index++) {
            ContextComponent component = merged.get(index);
            String kind = component.getKind();
            String canonical;
            if (ContextComponent.TOOLS.equals(kind)) {
                canonical = CanonicalText.canonicalJson(component.getText());
            } else {
                canonical = CanonicalText.normalize(component.getText());
            }
            if (canonical.length() == 0) {
                continue;
            }
            int budget = 0;
            String label = "";
            if (ContextComponent.APPLICATION.equals(kind)) {
                budget = applicationBudgetTokens;
                label = "application instructions";
            } else if (ContextComponent.PROJECT.equals(kind)) {
                budget = projectBudgetTokens;
                label = "project context";
            }
            String finalText = truncate(canonical, budget, counter, label);
            if (ContextComponent.TOOLS.equals(kind)) {
                rendered.append("TOOLS\n").append(finalText).append('\n');
            } else if (ContextComponent.PROJECT.equals(kind)) {
                rendered.append("PROJECT\n").append(finalText).append('\n');
            } else {
                rendered.append(finalText).append('\n');
            }
            String hash = Hashing.sha256Hex(kind + "\n" + finalText);
            signatures.put(kind, hash);
            names.add(kind);
            signatureInput.append(kind).append('=').append(hash).append('\n');
        }
        this.text = rendered.toString();
        this.signature = Hashing.sha256Hex(signatureInput.toString());
        this.componentSignatures = Collections.unmodifiableMap(signatures);
        this.componentNames = Collections.unmodifiableList(names);
    }

    public String getText() {
        return text;
    }

    /** One hash over every component's kind and rendered text. */
    public String getSignature() {
        return signature;
    }

    public Map<String, String> getComponentSignatures() {
        return componentSignatures;
    }

    public List<String> getComponentNames() {
        return componentNames;
    }

    private static ArrayList<ContextComponent> mergeByKind(List<ContextComponent> ordered) {
        ArrayList<ContextComponent> merged = new ArrayList<ContextComponent>();
        for (int index = 0; index < ordered.size(); index++) {
            ContextComponent current = ordered.get(index);
            if (merged.size() == 0) {
                merged.add(current);
                continue;
            }
            ContextComponent previous = merged.get(merged.size() - 1);
            if (previous.getKind().equals(current.getKind())) {
                merged.set(merged.size() - 1, new ContextComponent(previous.getKind(),
                    previous.getText() + "\n" + current.getText()));
            } else {
                merged.add(current);
            }
        }
        return merged;
    }

    private static String truncate(String text, int budgetTokens, TokenizerAdapter adapter,
                                   String label) {
        if (budgetTokens <= 0) {
            return text;
        }
        TokenCount count = adapter.count(text);
        if (count.getCount() <= budgetTokens) {
            return text;
        }
        String marker = "\n[" + label + " truncated: original " + text.length() + " chars, "
            + count.getCount() + " tokens]\n";
        int markerTokens = (int) adapter.count(marker).getCount();
        int keep = budgetTokens - markerTokens;
        if (keep < 1) {
            return marker;
        }
        String[] lines = text.split("\n", -1);
        StringBuilder kept = new StringBuilder();
        int used = 0;
        for (int index = 0; index < lines.length; index++) {
            int lineTokens = (int) adapter.count(lines[index]).getCount();
            if (used + lineTokens > keep) {
                break;
            }
            if (kept.length() > 0) {
                kept.append('\n');
            }
            kept.append(lines[index]);
            used += lineTokens;
        }
        if (kept.length() == 0) {
            int chars = Math.min(text.length(), Math.max(1, keep * 3));
            kept.append(text, 0, chars);
        }
        return kept + marker;
    }

    /** Deterministic order: kind rank first, then kind name, then raw text. */
    private static final class ComponentOrderComparator implements Comparator<ContextComponent> {
        public int compare(ContextComponent first, ContextComponent second) {
            int byRank = Integer.compare(first.rank(), second.rank());
            if (byRank != 0) {
                return byRank;
            }
            int byKind = first.getKind().compareTo(second.getKind());
            if (byKind != 0) {
                return byKind;
            }
            return first.getText().compareTo(second.getText());
        }
    }
}
