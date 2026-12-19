package com.tetherolide.token.adapters;

import java.util.ArrayList;
import java.util.List;
import com.tetherolide.token.TokenCount;

/** Uses a named provider-count callback when available, otherwise delegates to an inexact counter. */
public class OfficialCountAdapter implements TokenizerAdapter {

    private final String familyId;
    private final OfficialCountSource source;
    private final TokenizerAdapter fallback;

    public OfficialCountAdapter(String familyId, OfficialCountSource source, TokenizerAdapter fallback) {
        this.familyId = familyId;
        this.source = source;
        if (fallback == null) {
            this.fallback = new HeuristicAdapter();
        } else {
            this.fallback = fallback;
        }
    }

    public String familyId() {
        return familyId;
    }

    // Reports capability; each TokenCount states whether its own value was exact.
    public boolean isExact() {
        return source != null || fallback.isExact();
    }

    public TokenCount count(String text) {
        if (source == null) {
            return fallback.count(text);
        }
        long reported = source.count(text);
        if (reported >= 0) {
            return new TokenCount(reported, true);
        }
        return fallback.count(text);
    }

    public List<TokenCount> countBatch(List<String> texts) {
        ArrayList<TokenCount> result = new ArrayList<TokenCount>();
        if (texts == null) {
            return result;
        }
        for (int i = 0; i < texts.size(); i++) {
            result.add(count(texts.get(i)));
        }
        return result;
    }
}
