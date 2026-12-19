package com.tetherolide.token.adapters;

import com.tetherolide.token.ContentPart;
import com.tetherolide.token.MultimodalCounter;
import com.tetherolide.token.TokenCount;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Selects an adapter from a family hint. Priority per family: an official
 * provider count, then a configured local BPE tokenizer, then the heuristic.
 * Unknown families stay inexact heuristics unless a local tokenizer is set.
 */
public class TokenizerRegistry {

    public static final String FAMILY_GPT = "gpt";
    public static final String FAMILY_CLAUDE = "claude";
    public static final String FAMILY_GEMINI = "gemini";
    public static final String FAMILY_LLAMA = "llama";
    public static final String FAMILY_GENERIC = "generic";

    private final Map<String, TokenizerAdapter> adapters = new HashMap<String, TokenizerAdapter>();
    private final TokenizerAdapter fallback;

    public TokenizerRegistry(OfficialCountSource source) {
        this(source, null, null);
    }

    /**
     * Builds the registry and, when {@code localPath} is set, installs a
     * {@link LocalBpeAdapter} from that tokenizer.json.
     *
     * @param localPath   value of the {@code tokenizer.local.path} setting, or null
     * @param localFamily value of the optional {@code tokenizer.local.family}
     *                    setting; when empty the local tokenizer applies to every
     *                    family as the local fallback, otherwise it is registered
     *                    under that family or exact tokenizer id
     */
    public TokenizerRegistry(OfficialCountSource source, String localPath, String localFamily) {
        HeuristicAdapter heuristic = new HeuristicAdapter();
        TokenizerAdapter local = null;
        if (localPath != null && localPath.trim().length() > 0) {
            local = LocalBpeAdapter.load(localPath, localFamily);
        }

        String localKey = localFamily == null ? "" : localFamily.trim().toLowerCase(Locale.ROOT);

        TokenizerAdapter generic = heuristic;
        putKnownFamilies(source, heuristic);
        adapters.put(FAMILY_GENERIC, heuristic);
        if (local != null && localKey.length() == 0) {
            generic = local;
            adapters.put(FAMILY_GENERIC, local);
            putKnownFamilies(source, local);
        } else if (local != null) {
            adapters.put(localKey, local);
            String mapped = mapFamily(localKey);
            if (FAMILY_GENERIC.equals(mapped)) {
                adapters.put(mapped, local);
            } else {
                adapters.put(mapped, new OfficialCountAdapter(mapped, source, local));
            }
        }
        this.fallback = generic;
    }

    private void putKnownFamilies(OfficialCountSource source, TokenizerAdapter localFallback) {
        adapters.put(FAMILY_GPT, new OfficialCountAdapter(FAMILY_GPT, source, localFallback));
        adapters.put(FAMILY_CLAUDE, new OfficialCountAdapter(FAMILY_CLAUDE, source, localFallback));
        adapters.put(FAMILY_GEMINI, new OfficialCountAdapter(FAMILY_GEMINI, source, localFallback));
        adapters.put(FAMILY_LLAMA, new OfficialCountAdapter(FAMILY_LLAMA, source, localFallback));
    }

    public TokenizerAdapter adapterFor(String familyHint) {
        if (familyHint != null) {
            TokenizerAdapter exact = adapters.get(familyHint.trim().toLowerCase(Locale.ROOT));
            if (exact != null) {
                return exact;
            }
        }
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

    public String familyIdFor(String familyHint) {
        return mapFamily(familyHint);
    }

    private static String mapFamily(String familyHint) {
        if (familyHint == null) {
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
