package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.search.SearchService;
import com.tetherolide.token.TokenCount;
import com.tetherolide.token.TokenEstimator;
import com.tetherolide.token.adapters.TokenizerAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Fetches ranked history hits and drops anything already present in the recent window. */
public class ContextRetriever {

    /** Named injection point so retrieval tests need no database. */
    public interface HistorySearch {
        List<SearchHit> find(SearchQuery query);
    }

    /** Bridges the injected interface to the indexed search service. */
    public static final class SearchServiceSource implements HistorySearch {
        private final SearchService search;

        public SearchServiceSource(SearchService search) {
            this.search = search;
        }

        public List<SearchHit> find(SearchQuery query) {
            return this.search.search(query);
        }
    }

    private static final int DEFAULT_MAX_ITEMS = 5;
    private static final int DEFAULT_MAX_TOKENS = 512;

    private final HistorySearch source;
    private final int maxItems;
    private final int maxTokens;
    private final TokenizerAdapter adapter;
    private final ContextProfile profile;

    public ContextRetriever(HistorySearch source) {
        this(source, DEFAULT_MAX_ITEMS, DEFAULT_MAX_TOKENS, new TokenEstimator());
    }

    public ContextRetriever(HistorySearch source, int maxItems, int maxTokens,
                            TokenizerAdapter adapter) {
        this(source, maxItems, maxTokens, adapter, null);
    }

    public ContextRetriever(HistorySearch source, int maxItems, int maxTokens,
                            TokenizerAdapter adapter, ContextProfile profile) {
        if (source == null) {
            throw new IllegalArgumentException("HistorySearch is required");
        }
        this.source = source;
        this.maxItems = maxItems > 0 ? maxItems : DEFAULT_MAX_ITEMS;
        this.maxTokens = maxTokens > 0 ? maxTokens : DEFAULT_MAX_TOKENS;
        this.adapter = adapter == null ? new TokenEstimator() : adapter;
        this.profile = profile;
    }

    /** Returns at most maxItems hits, best score first, excluding the recent window. */
    public List<RetrievedItem> retrieve(String currentInput, List<ChatMessage> recentMessages) {
        return retrieve(currentInput, recentMessages, this.profile);
    }

    /**
     * Profile-aware retrieval. A profile only shifts the item cap by its fixed depth
     * delta; the token cap is unchanged. A null profile keeps the configured cap.
     */
    public List<RetrievedItem> retrieve(String currentInput, List<ChatMessage> recentMessages,
                                        ContextProfile activeProfile) {
        int itemLimit = this.maxItems;
        if (activeProfile != null) {
            itemLimit = Math.max(1, this.maxItems + activeProfile.getRetrievalDepthDelta());
        }
        ArrayList<RetrievedItem> result = new ArrayList<RetrievedItem>();
        if (currentInput == null || currentInput.length() == 0) {
            return result;
        }

        Set<String> seenIds = new HashSet<String>();
        Set<String> seenTexts = new HashSet<String>();
        if (recentMessages != null) {
            for (int index = 0; index < recentMessages.size(); index++) {
                ChatMessage message = recentMessages.get(index);
                if (message == null) {
                    continue;
                }
                if (message.getId() != null) {
                    seenIds.add(message.getId().toString());
                }
                String text = message.getText();
                if (text != null && text.length() > 0) {
                    seenTexts.add(Integer.toString(text.hashCode()));
                }
            }
        }

        SearchQuery query = new SearchQuery();
        query.setText(currentInput);
        // Fetch a little extra so duplicates in the recent window do not starve the result.
        query.setLimit(Math.max(itemLimit * 2, 10));
        List<SearchHit> hits = this.source.find(query);
        if (hits == null || hits.size() == 0) {
            return result;
        }

        ArrayList<SearchHit> ranked = new ArrayList<SearchHit>(hits);
        Collections.sort(ranked, new ScoreDescComparator());

        long used = 0;
        for (int index = 0; index < ranked.size() && result.size() < itemLimit; index++) {
            SearchHit hit = ranked.get(index);
            String id = hit.getMessageId() == null ? "" : hit.getMessageId().toString();
            if (id.length() > 0 && seenIds.contains(id)) {
                continue;
            }
            String text = hit.getSnippet();
            if (text == null || text.length() == 0) {
                continue;
            }
            String signature = Integer.toString(text.hashCode());
            if (seenTexts.contains(signature)) {
                continue;
            }
            TokenCount count = this.adapter.count(text);
            if (used + count.getCount() > this.maxTokens) {
                continue;
            }
            seenIds.add(id);
            seenTexts.add(signature);
            used += count.getCount();
            result.add(new RetrievedItem(text, hit.getScore(), hit.getRole(), id));
        }
        return result;
    }

    private static final class ScoreDescComparator implements Comparator<SearchHit> {
        public int compare(SearchHit first, SearchHit second) {
            int byScore = Double.compare(second.getScore(), first.getScore());
            if (byScore != 0) {
                return byScore;
            }
            int byTime = Long.compare(second.getCreatedAt(), first.getCreatedAt());
            if (byTime != 0) {
                return byTime;
            }
            return idOf(first).compareTo(idOf(second));
        }

        private String idOf(SearchHit hit) {
            return hit.getMessageId() == null ? "" : hit.getMessageId().toString();
        }
    }
}
