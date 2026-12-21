package com.tetherolide.ui.palette;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.Conversation;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.ui.accessibility.Shortcuts;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

/**
 * Keyboard-first command palette overlay. Database and search work runs on the
 * application executor; only the resulting rows are applied on the FX thread.
 */
public final class CommandPalette {

    private static final int SOURCE_LIMIT = 100;
    private static final int MIN_SEARCH_LENGTH = 2;
    private static final double PANEL_WIDTH = 640.0;

    private final AppState state;
    private final PaletteActions actions;
    private final StackPane overlay = new StackPane();
    private final VBox panel = new VBox(8);
    private final TextField field = new TextField();
    private final ListView<PaletteEntry> results = new ListView<PaletteEntry>();
    private final Label status = new Label();
    private final ArrayList<PaletteEntry> localEntries = new ArrayList<PaletteEntry>();
    private final ArrayList<PaletteEntry> searchEntries = new ArrayList<PaletteEntry>();
    private final PaletteRequestState sourceState = new PaletteRequestState();
    private final PaletteRequestState searchState = new PaletteRequestState();
    private boolean open;
    private boolean updatingField;
    private Node previousFocus;

    public CommandPalette(AppState stateValue, PaletteActions actionsValue) {
        this.state = stateValue;
        this.actions = actionsValue;
        build();
    }

    /** Overlay node; hidden and unmanaged until the palette opens. */
    public StackPane overlay() {
        return overlay;
    }

    public boolean isOpen() {
        return open;
    }

    public void open() {
        Scene scene = overlay.getScene();
        if (scene == null) {
            return;
        }
        if (!open) {
            previousFocus = scene.getFocusOwner();
            open = true;
            overlay.setVisible(true);
            overlay.setManaged(true);
        }
        searchState.cancel();
        sourceState.cancel();
        searchEntries.clear();
        localEntries.clear();
        localEntries.addAll(actions.staticEntries());
        updatingField = true;
        field.setText("");
        updatingField = false;
        results.getItems().clear();
        refilter();
        loadSources();
        field.requestFocus();
    }

    public void close() {
        dismiss(true);
    }

    private void dismiss(boolean restoreFocus) {
        if (!open) {
            return;
        }
        open = false;
        searchState.cancel();
        sourceState.cancel();
        overlay.setVisible(false);
        overlay.setManaged(false);
        Node focus = previousFocus;
        previousFocus = null;
        if (restoreFocus && focus != null) {
            focus.requestFocus();
        }
    }

    private void build() {
        overlay.getStyleClass().add("palette-overlay");
        overlay.setVisible(false);
        overlay.setManaged(false);
        overlay.setOnMousePressed(new OverlayClickHandler());

        panel.getStyleClass().add("palette-panel");
        panel.setMaxWidth(PANEL_WIDTH);
        StackPane.setAlignment(panel, Pos.TOP_CENTER);
        StackPane.setMargin(panel, new Insets(72, 24, 24, 24));

        field.setPromptText("Type a command, workspace or search text");
        field.getStyleClass().add("palette-field");
        field.setAccessibleText("Command palette query");
        field.textProperty().addListener(new FilterListener());
        PaletteKeyHandler keys = new PaletteKeyHandler();
        field.addEventFilter(KeyEvent.KEY_PRESSED, keys);

        status.getStyleClass().add("label-muted");
        setStatusText("Type to filter. Enter to open, Esc to close.");

        // The results list is focusable so screen readers can follow selection.
        results.setFocusTraversable(true);
        results.getStyleClass().add("palette-results");
        results.setPrefHeight(340);
        results.setAccessibleText("Command palette results");
        results.setCellFactory(new PaletteCellFactory());
        results.setOnMouseClicked(new ResultClickHandler());
        results.addEventFilter(KeyEvent.KEY_PRESSED, keys);
        results.getSelectionModel().selectedItemProperty().addListener(new SelectionAnnouncer());
        VBox.setVgrow(results, Priority.ALWAYS);
        // Tab is a focus trap inside the palette, not a walk into the workspace.
        overlay.addEventFilter(KeyEvent.KEY_PRESSED, new TabScopeFilter());

        panel.getChildren().add(field);
        panel.getChildren().add(status);
        panel.getChildren().add(results);
        overlay.getChildren().add(panel);
    }

    private void refilter() {
        String query = PaletteQuery.normalize(field.getText());
        ArrayList<PaletteEntry> combined = new ArrayList<PaletteEntry>();
        if (query.length() >= MIN_SEARCH_LENGTH && searchEntries.size() == 0) {
            combined.add(new PaletteEntry(PaletteEntry.SEARCH,
                "Search everything for \"" + query + "\"",
                "Conversations and knowledge", query));
        }
        combined.addAll(localEntries);
        combined.addAll(searchEntries);
        ArrayList<PaletteEntry> ranked =
            FuzzyRanker.rank(query, combined, FuzzyRanker.MAX_RESULTS);
        results.getItems().setAll(ranked);
        if (!ranked.isEmpty()) {
            results.getSelectionModel().select(0);
        }
        updateStatus(ranked.size(), query);
    }

    private void updateStatus(int count, String query) {
        if (searchState.isLoading()) {
            setStatusText("Searching...");
            return;
        }
        if (sourceState.isLoading()) {
            setStatusText("Loading sources...");
            return;
        }
        if (query.length() == 0) {
            setStatusText("Type to filter. Enter to open, Esc to close.");
            return;
        }
        String noun = count == 1 ? " result" : " results";
        setStatusText(count + noun + ". Enter to open, Esc to close.");
    }

    /** Updates the visible status and announces the change to assistive technology. */
    private void setStatusText(String text) {
        status.setText(text);
        status.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }

    private void moveSelection(int delta) {
        int size = results.getItems().size();
        if (size == 0) {
            return;
        }
        int index = results.getSelectionModel().getSelectedIndex();
        int next = index + delta;
        if (next < 0) {
            next = size - 1;
        } else if (next >= size) {
            next = 0;
        }
        results.getSelectionModel().select(next);
        results.scrollTo(next);
    }

    private void activateSelected() {
        PaletteEntry entry = results.getSelectionModel().getSelectedItem();
        if (entry == null) {
            return;
        }
        if (PaletteEntry.SEARCH.equals(entry.getKind())) {
            runGlobalSearch(entry.getTarget());
            return;
        }
        dismiss(false);
        actions.activate(entry);
    }

    private void loadSources() {
        int requestId = sourceState.begin();
        try {
            state.getExecutor().submit(new LoadSourcesTask(requestId));
        } catch (RuntimeException error) {
            sourceState.accept(requestId);
            setStatusText("Sources unavailable: " + error.getMessage());
        }
    }

    private void runGlobalSearch(String rawQuery) {
        String query = PaletteQuery.normalize(rawQuery);
        if (query.length() == 0) {
            return;
        }
        int requestId = searchState.begin();
        setStatusText("Searching...");
        try {
            state.getExecutor().submit(new GlobalSearchTask(requestId, query));
        } catch (RuntimeException error) {
            searchState.accept(requestId);
            setStatusText("Search unavailable: " + error.getMessage());
        }
    }

    private class LoadSourcesTask implements Runnable {

        private final int requestId;

        LoadSourcesTask(int requestIdValue) {
            this.requestId = requestIdValue;
        }

        public void run() {
            ArrayList<PaletteEntry> loaded = new ArrayList<PaletteEntry>();
            String error = null;
            try {
                List<Conversation> conversations =
                    state.getConversations().list(SOURCE_LIMIT, 0);
                for (int index = 0; index < conversations.size(); index++) {
                    Conversation conversation = conversations.get(index);
                    String title = conversation.getTitle();
                    if (title == null || title.length() == 0) {
                        title = "Untitled conversation";
                    }
                    loaded.add(new PaletteEntry(PaletteEntry.CONVERSATION, title,
                        "Chat conversation", conversation.getId().toString()));
                }
                List<KnowledgeItem> items = state.getKnowledge().list(SOURCE_LIMIT, 0);
                for (int index = 0; index < items.size(); index++) {
                    KnowledgeItem item = items.get(index);
                    String title = item.getTitle();
                    if (title == null || title.length() == 0) {
                        title = "Untitled knowledge item";
                    }
                    loaded.add(new PaletteEntry(PaletteEntry.KNOWLEDGE, title,
                        item.getSourceType(), item.getId().toString()));
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new ApplySourcesTask(requestId, loaded, error));
        }
    }

    private class ApplySourcesTask implements Runnable {

        private final int requestId;
        private final ArrayList<PaletteEntry> loaded;
        private final String error;

        ApplySourcesTask(int requestIdValue, ArrayList<PaletteEntry> loadedValue,
                         String errorValue) {
            this.requestId = requestIdValue;
            this.loaded = loadedValue;
            this.error = errorValue;
        }

        public void run() {
            if (!sourceState.accept(requestId) || !open) {
                return;
            }
            localEntries.clear();
            localEntries.addAll(actions.staticEntries());
            localEntries.addAll(loaded);
            refilter();
            if (error != null) {
                setStatusText("Some sources unavailable: " + error);
            }
        }
    }

    private class GlobalSearchTask implements Runnable {

        private final int requestId;
        private final String query;

        GlobalSearchTask(int requestIdValue, String queryValue) {
            this.requestId = requestIdValue;
            this.query = queryValue;
        }

        public void run() {
            ArrayList<PaletteEntry> hits = new ArrayList<PaletteEntry>();
            String error = null;
            try {
                SearchQuery searchQuery = new SearchQuery();
                searchQuery.setText(query);
                searchQuery.setLimit(FuzzyRanker.MAX_RESULTS);
                List<SearchHit> messages = state.getSearch().search(searchQuery);
                for (int index = 0; index < messages.size(); index++) {
                    SearchHit hit = messages.get(index);
                    String snippet = hit.getSnippet();
                    if (snippet == null || snippet.length() == 0) {
                        snippet = "Conversation message";
                    }
                    String conversationId = hit.getConversationId() == null
                        ? "" : hit.getConversationId().toString();
                    hits.add(new PaletteEntry(PaletteEntry.CONVERSATION, snippet,
                        "Message in conversation", conversationId));
                }
                List<KnowledgeItem> items =
                    state.getKnowledge().search(query, FuzzyRanker.MAX_RESULTS, 0);
                for (int index = 0; index < items.size(); index++) {
                    KnowledgeItem item = items.get(index);
                    String title = item.getTitle();
                    if (title == null || title.length() == 0) {
                        title = "Untitled knowledge item";
                    }
                    hits.add(new PaletteEntry(PaletteEntry.KNOWLEDGE, title,
                        item.getSourceType(), item.getId().toString()));
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new ApplySearchTask(requestId, hits, error));
        }
    }

    private class ApplySearchTask implements Runnable {

        private final int requestId;
        private final ArrayList<PaletteEntry> hits;
        private final String error;

        ApplySearchTask(int requestIdValue, ArrayList<PaletteEntry> hitsValue,
                        String errorValue) {
            this.requestId = requestIdValue;
            this.hits = hitsValue;
            this.error = errorValue;
        }

        public void run() {
            if (!searchState.accept(requestId) || !open) {
                return;
            }
            searchEntries.clear();
            searchEntries.addAll(hits);
            refilter();
            if (error != null) {
                setStatusText("Search failed: " + error);
            }
        }
    }

    private class FilterListener implements ChangeListener<String> {

        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            if (updatingField || !open) {
                return;
            }
            searchState.cancel();
            searchEntries.clear();
            refilter();
        }
    }

    private class PaletteKeyHandler implements EventHandler<KeyEvent> {

        public void handle(KeyEvent event) {
            KeyCode code = event.getCode();
            if (code == KeyCode.ESCAPE) {
                close();
                event.consume();
            } else if (code == KeyCode.DOWN) {
                moveSelection(1);
                event.consume();
            } else if (code == KeyCode.UP) {
                moveSelection(-1);
                event.consume();
            } else if (code == KeyCode.ENTER) {
                activateSelected();
                event.consume();
            } else if (code == KeyCode.K && Shortcuts.isPrimaryDown(event)) {
                close();
                event.consume();
            }
        }
    }

    private class TabScopeFilter implements EventHandler<KeyEvent> {

        public void handle(KeyEvent event) {
            if (event.getCode() != KeyCode.TAB) {
                return;
            }
            event.consume();
            if (field.isFocused()) {
                results.requestFocus();
            } else {
                field.requestFocus();
            }
        }
    }

    private class SelectionAnnouncer implements ChangeListener<PaletteEntry> {

        public void changed(ObservableValue<? extends PaletteEntry> source,
                            PaletteEntry oldValue, PaletteEntry newValue) {
            if (newValue == null) {
                field.setAccessibleHelp("");
            } else {
                field.setAccessibleHelp("Selected " + newValue.getKindLabel()
                    + ": " + newValue.getLabel());
            }
            field.notifyAccessibleAttributeChanged(AccessibleAttribute.HELP);
        }
    }

    private class OverlayClickHandler implements EventHandler<MouseEvent> {

        public void handle(MouseEvent event) {
            if (event.getTarget() == overlay) {
                close();
            }
        }
    }

    private class ResultClickHandler implements EventHandler<MouseEvent> {

        public void handle(MouseEvent event) {
            if (event.getClickCount() == 2) {
                activateSelected();
            }
        }
    }

    private class PaletteCellFactory implements
            Callback<ListView<PaletteEntry>, ListCell<PaletteEntry>> {

        public ListCell<PaletteEntry> call(ListView<PaletteEntry> view) {
            return new PaletteResultCell();
        }
    }

    private class PaletteResultCell extends ListCell<PaletteEntry> {

        private final Label label = new Label();
        private final Label detail = new Label();
        private final VBox box = new VBox(2, label, detail);

        PaletteResultCell() {
            label.getStyleClass().add("palette-result-title");
            detail.getStyleClass().add("palette-result-detail");
        }

        protected void updateItem(PaletteEntry item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            label.setText(item.getLabel());
            String extra = item.getDetail();
            detail.setText(extra.length() == 0
                ? item.getKindLabel() : item.getKindLabel() + " - " + extra);
            setText(null);
            setGraphic(box);
            // The cell renders a VBox, so the name has to be set explicitly.
            setAccessibleText(item.getLabel() + ", " + detail.getText());
        }
    }
}
