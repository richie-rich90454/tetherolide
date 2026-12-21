package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.TextFormat;
import com.tetherolide.ui.components.Ui;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The result tables, their selections, pagination and page loading. */
final class LibraryPageController implements LibraryRefreshTask.Host {

    /** Library state the page loader reads and the table selections it restores. */
    interface Host extends KnowledgeTablePart.Host, ConversationTablePart.Host {
        String queryText();

        boolean conversationMode();

        boolean favoritesOnly();

        boolean archivedOnly();

        String selectedTag();

        UUID selectedCollection();

        String sortKey();

        boolean oldestFirst();

        UUID selectedKnowledgeId();

        UUID selectedHitId();

        void knowledgeRestored(KnowledgeItem item);

        void hitRestored(SearchHit hit);

        void knowledgeCleared();

        void hitCleared();

        void updateSortIndicator();

        void clearStatus();

        void showError(String message);
    }

    private static final int PAGE_SIZE = 25;

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final LibraryBackground background;
    private final LibrarySidebar sidebar;
    private final Host host;
    private final KnowledgeTablePart knowledgeTable;
    private final ConversationTablePart conversationTable;
    private final StackPane tableStack = new StackPane();
    private final Label pageStatus = Ui.muted("");
    private final Label totalValue = new Label("—");
    private final Label favoriteValue = new Label("—");
    private final Label tagValue = new Label("—");
    private final Button previousButton = pageButton("Previous", "Previous page of results", -1);
    private final Button nextButton = pageButton("Next", "Next page of results", 1);
    private int offset;
    private int currentResultCount;
    private boolean requestRunning;
    private boolean pendingRefresh;

    LibraryPageController(AppState state, KnowledgeCollectionRepository collections,
                           LibraryBackground background, LibrarySidebar sidebar, Host host) {
        this.state = state;
        this.collections = collections;
        this.background = background;
        this.sidebar = sidebar;
        this.host = host;
        this.knowledgeTable = new KnowledgeTablePart(host);
        this.conversationTable = new ConversationTablePart(host);
        pageStatus.setAccessibleRole(AccessibleRole.TEXT);
    }

    void build() {
        tableStack.getChildren().setAll(knowledgeTable.table());
        VBox.setVgrow(tableStack, Priority.ALWAYS);
    }

    KnowledgeTablePart knowledgeTable() {
        return knowledgeTable;
    }

    StackPane tableStack() {
        return tableStack;
    }

    Label pageStatus() {
        return pageStatus;
    }

    Button previousButton() {
        return previousButton;
    }

    Button nextButton() {
        return nextButton;
    }

    HBox statistics() {
        HBox stats = new HBox(14, statistic("Items", totalValue),
            statistic("Favorites", favoriteValue), statistic("Tags", tagValue));
        stats.setAlignment(Pos.CENTER_RIGHT);
        stats.getStyleClass().add("library-statistics");
        return stats;
    }

    void showItemsTable() {
        tableStack.getChildren().setAll(knowledgeTable.table());
    }

    void showConversationsTable() {
        tableStack.getChildren().setAll(conversationTable.table());
    }

    void resetOffset() {
        offset = 0;
    }

    void refresh() {
        if (requestRunning) {
            pendingRefresh = true;
            return;
        }
        requestRunning = true;
        host.clearStatus();
        boolean accepted = background.execute(new LibraryRefreshTask(state, collections,
            this, host.queryText(), host.conversationMode(), host.favoritesOnly(),
            host.archivedOnly(), host.selectedTag(), host.sortKey(), host.oldestFirst(),
            offset, host.selectedCollection()));
        if (!accepted) {
            requestRunning = false;
            host.showError("Library is busy. Try again in a moment.");
        }
    }

    public void applyKnowledgePage(List<KnowledgeItem> items, int count, int itemCount,
                                    int favoriteCount, int archivedCount, List<String> tags,
                                    List<KnowledgeCollection> collectionList,
                                    List<Integer> collectionCounts) {
        requestRunning = false;
        UUID previousSelection = host.selectedKnowledgeId();
        currentResultCount = count;
        knowledgeTable.rows().setAll(items);
        conversationTable.rows().clear();
        totalValue.setText(Integer.toString(itemCount));
        favoriteValue.setText(Integer.toString(favoriteCount));
        tagValue.setText(Integer.toString(tags.size()));
        sidebar.updateCounts(itemCount, favoriteCount, archivedCount);
        sidebar.rebuildTags(tags);
        sidebar.rebuildCollections(collectionList, collectionCounts);
        updatePagination(count, items.size());
        host.updateSortIndicator();
        host.clearStatus();
        restoreKnowledge(previousSelection);
        runPendingRefresh();
    }

    public void applyConversationPage(List<SearchHit> hits, String term) {
        requestRunning = false;
        UUID previousSelection = host.selectedHitId();
        boolean hasMore = hits.size() > PAGE_SIZE;
        ArrayList<SearchHit> visibleHits = new ArrayList<SearchHit>();
        int count = Math.min(PAGE_SIZE, hits.size());
        for (int index = 0; index < count; index++) {
            visibleHits.add(hits.get(index));
        }
        conversationTable.rows().setAll(visibleHits);
        knowledgeTable.rows().clear();
        currentResultCount = visibleHits.size();
        pageStatus.setText(visibleHits.isEmpty() ? "No matching messages"
            : "Page " + (offset / PAGE_SIZE + 1) + " · "
                + TextFormat.plural(visibleHits.size(), "message", "messages"));
        previousButton.setDisable(offset <= 0);
        nextButton.setDisable(!hasMore);
        host.clearStatus();
        restoreHit(previousSelection);
        runPendingRefresh();
    }

    public void failRequest(RuntimeException error) {
        requestRunning = false;
        String message = error.getMessage();
        host.showError("Could not load the library: "
            + (message == null ? error.getClass().getSimpleName() : message));
        runPendingRefresh();
    }

    private void restoreKnowledge(UUID previousSelection) {
        if (previousSelection == null) {
            return;
        }
        KnowledgeItem reloaded = knowledgeTable.findRow(previousSelection);
        if (reloaded != null) {
            host.knowledgeRestored(reloaded);
            knowledgeTable.table().getSelectionModel().select(reloaded);
        } else {
            host.knowledgeCleared();
        }
    }

    private void restoreHit(UUID previousSelection) {
        if (previousSelection == null) {
            return;
        }
        SearchHit reloaded = conversationTable.findHit(previousSelection);
        if (reloaded != null) {
            host.hitRestored(reloaded);
            conversationTable.table().getSelectionModel().select(reloaded);
        } else {
            host.hitCleared();
        }
    }

    private void runPendingRefresh() {
        if (pendingRefresh) {
            pendingRefresh = false;
            refresh();
        }
    }

    private void updatePagination(int count, int pageItems) {
        pageStatus.setText(LibraryText.pageSummary(offset, pageItems, count));
        previousButton.setDisable(offset <= 0);
        nextButton.setDisable(offset + PAGE_SIZE >= count);
    }

    private void changePage(int direction) {
        offset = Math.max(0, offset + direction * PAGE_SIZE);
        refresh();
    }

    private HBox statistic(String label, Label value) {
        value.getStyleClass().add("library-stat-value");
        Label caption = new Label(label);
        caption.getStyleClass().add("library-stat-label");
        HBox box = new HBox(4, caption, value);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("library-stat");
        return box;
    }

    private Button pageButton(String text, String accessibleText, final int direction) {
        Button button = new Button(text);
        button.getStyleClass().add("subtle-button");
        button.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                changePage(direction);
            }
        });
        FocusSupport.install(button, accessibleText);
        return button;
    }
}
