package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.CountOptions;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import javafx.application.Platform;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Loads one page of knowledge entries or conversation hits off the FX thread. */
final class LibraryRefreshTask implements Runnable {

    /** Receives the loaded page back on the FX thread. */
    interface Host {
        void applyKnowledgePage(List<KnowledgeItem> items, int count, int itemCount,
                                int favoriteCount, int archivedCount, List<String> tags,
                                List<KnowledgeCollection> collectionList,
                                List<Integer> collectionCounts);

        void applyConversationPage(List<SearchHit> hits, String term);

        void failRequest(RuntimeException error);
    }

    private static final int PAGE_SIZE = 25;

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final Host host;
    private final String term;
    private final boolean conversations;
    private final boolean favoriteOnly;
    private final boolean archiveOnly;
    private final String tag;
    private final String sort;
    private final boolean ascending;
    private final int resultOffset;
    private final UUID resultCollection;

    LibraryRefreshTask(AppState state, KnowledgeCollectionRepository collections, Host host,
                        String term, boolean conversations, boolean favoriteOnly,
                        boolean archiveOnly, String tag, String sort, boolean ascending,
                        int resultOffset, UUID resultCollection) {
        this.state = state;
        this.collections = collections;
        this.host = host;
        this.term = term;
        this.conversations = conversations;
        this.favoriteOnly = favoriteOnly;
        this.archiveOnly = archiveOnly;
        this.tag = tag;
        this.sort = sort;
        this.ascending = ascending;
        this.resultOffset = resultOffset;
        this.resultCollection = resultCollection;
    }

    public void run() {
        try {
            if (conversations) {
                loadConversations();
            } else {
                loadKnowledge();
            }
        } catch (final RuntimeException error) {
            Platform.runLater(new Runnable() {
                public void run() {
                    host.failRequest(error);
                }
            });
        }
    }

    private void loadConversations() {
        List<SearchHit> hits = new ArrayList<SearchHit>();
        if (term.length() > 0) {
            SearchQuery search = new SearchQuery();
            search.setText(term);
            search.setLimit(PAGE_SIZE + 1);
            search.setOffset(resultOffset);
            hits = state.getSearch().search(search);
        }
        final List<SearchHit> loaded = hits;
        Platform.runLater(new Runnable() {
            public void run() {
                host.applyConversationPage(loaded, term);
            }
        });
    }

    private void loadKnowledge() {
        final List<KnowledgeItem> items;
        final int count;
        if (resultCollection != null) {
            items = collections.items(resultCollection, term, tag, PAGE_SIZE, resultOffset);
            count = collections.countItems(resultCollection, term, tag);
        } else {
            items = state.getKnowledge().list(term, favoriteOnly, archiveOnly, tag, sort,
                ascending, PAGE_SIZE, resultOffset);
            CountOptions options = CountOptions.active();
            if (favoriteOnly) {
                options = options.withFavorites();
            }
            if (archiveOnly) {
                options = options.withArchived();
            }
            count = state.getKnowledge().count(term, options, tag);
        }
        final int itemCount = state.getKnowledge().count(CountOptions.active(), null);
        final int favoriteCount = state.getKnowledge().count(CountOptions.favorites(), null);
        final int archivedCount = state.getKnowledge().count(CountOptions.archived(), null);
        final List<String> tags = state.getKnowledge().tags();
        final List<KnowledgeCollection> collectionList =
            collections.list(KnowledgeCollectionRepository.MAX_PAGE_SIZE, 0);
        final List<Integer> collectionCounts = new ArrayList<Integer>();
        for (int index = 0; index < collectionList.size(); index++) {
            collectionCounts.add(Integer.valueOf(collections.countItems(
                collectionList.get(index).getId())));
        }
        Platform.runLater(new Runnable() {
            public void run() {
                host.applyKnowledgePage(items, count, itemCount, favoriteCount, archivedCount,
                    tags, collectionList, collectionCounts);
            }
        });
    }
}
