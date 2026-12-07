package com.tetherolide.token.adapters;

import com.tetherolide.token.ContentPart;
import com.tetherolide.token.MultimodalCounter;
import com.tetherolide.token.TokenCount;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Selects an adapter from a family hint; unknown families stay inexact heuristics. */
public class TokenizerRegistry {

    public static final String FAMILY_GPT = "gpt";
    public static final String FAMILY_CLAUDE = "claude";
    public static final String FAMILY_GEMINI = "gemini";
    public static final String FAMILY_LLAMA = "llama";
    public static final String FAMILY_GENERIC = "generic";

    private final Map<String, TokenizerAdapter> adapters = new HashMap<String, TokenizerAdapter>();
    private final TokenizerAdapter fallback;

    public TokenizerRegistry(OfficialCountSource source) {
        HeuristicAdapter heuristic = new HeuristicAdapter();
        this.fallback = heuristic;
        // Family keywords only; individual model names never appear here.
        adapters.put(FAMILY_GPT, new OfficialCountAdapter(FAMILY_GPT, source, heuristic));
        adapters.put(FAMILY_CLAUDE, new OfficialCountAdapter(FAMILY_CLAUDE, source, heuristic));
        adapters.put(FAMILY_GEMINI, new OfficialCountAdapter(FAMILY_GEMINI, source, heuristic));
        adapters.put(FAMILY_LLAMA, new OfficialCountAdapter(FAMILY_LLAMA, source, heuristic));
        adapters.put(FAMILY_GENERIC, heuristic);
    }

    public TokenizerAdapter adapterFor(String familyHint) {
        String family = familyIdFor(familyHint);
        TokenizerAdapter found = adapters.get(family);
        if (found == null) {
            return fallback;
        }
        return found;
    }

    /** Counts text and non-text parts with the adapter chosen for the family hint. */
    public TokenCount countParts(String familyHint, List<ContentPart> parts) {
        return new MultimodalCounter(adapterFor(familyHint)).count(parts);
    }

    public String familyIdFor(String familyHint) {        if (familyHint == null) {
            return FAMILY_GENERIC;
        }
        String lower = familyHint.toLowerCase(Locale.ROOT);
        if (lower.indexOf("gpt") >= 0 || lower.indexOf("openai") >= 0) {
            return FAMILY_GPT;
        }
        if (lower.indexOf("claude") >= 0 || lower.indexOf("anthropic") >= 0) {
            return FAMILY_CLAUDE;
        }
        if (lower.indexOf("gemini") >= 0 || lower.indexOf("google") >= 0) {
            return FAMILY_GEMINI;
        }
        if (lower.indexOf("llama") >= 0 || lower.indexOf("meta") >= 0) {
            return FAMILY_LLAMA;
        }
        return FAMILY_GENERIC;
    }
}
