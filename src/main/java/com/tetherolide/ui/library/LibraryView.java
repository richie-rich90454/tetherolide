package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.knowledge.KnowledgeService;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.search.SearchService;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Library environment: editable knowledge items and indexed conversation search. */
public class LibraryView {

    private static final int PAGE_SIZE = 25;

    private final AppState state;
    // A bounded queue keeps repeated clicks from accumulating database work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("library"), new ThreadPoolExecutor.AbortPolicy());

    private final ToggleGroup sourceGroup = new ToggleGroup();
    private final ToggleButton knowledgeToggle = new ToggleButton("All knowledge");
    private final ToggleButton conversationToggle = new ToggleButton("Conversations");

    private final TextField query = new TextField();
    private final TextField titleField = new TextField();
    private final TextField sourceTypeField = new TextField();
    private final TextField tagsField = new TextField();
    private final TextArea textField = new TextArea();

    private final SectionCard formCard;
    private final HBox pagination = new HBox(8);
    private final Label pageNumber = new Label("1");
    private final Button previousButton = Ui.button("Previous", "subtle-button",
        new PreviousHandler());
    private final Button nextButton = Ui.button("Next", "subtle-button", new NextHandler());
    private final Label status = Ui.status("Ready");
    private final Button searchButton = Ui.button("Search", "primary-button",
        new SearchHandler());
    private final Button addButton = Ui.button("Add knowledge", "primary-button",
        new AddHandler());

    private final ObservableList<ResultRow> results = FXCollections.observableArrayList();
    private final ListView<ResultRow> resultList = new ListView<ResultRow>(results);
    private final VBox resultArea = new VBox(8);
    private final VBox previewArea = new VBox(8);
    private final TextArea preview = new TextArea();
    private final Button deleteButton = Ui.button("Delete item", "danger-button",
        new DeleteHandler());

    private final EmptyState noQuery = new EmptyState("library", "Search your library",
        "Enter a term above, then select Search. Leave it blank to list all knowledge.");
    private final EmptyState noResults = new EmptyState("search", "No matches",
        "Try different keywords or add a knowledge item.");
    private final EmptyState noPreview = new EmptyState("library", "Nothing selected",
        "Select a result to read its details here.");

    private final ArrayList<KnowledgeItem> knowledgeItems = new ArrayList<KnowledgeItem>();
    private final ArrayList<SearchHit> searchHits = new ArrayList<SearchHit>();

    private boolean conversationMode = false;
    private int conversationOffset = 0;
    private KnowledgeItem selectedKnowledge = null;
    private boolean searchRunning = false;

    public LibraryView(AppState stateValue) {
        this.state = stateValue;

        query.getStyleClass().add("search-field");
        query.setPromptText("Filter knowledge by title or tag");
        titleField.getStyleClass().add("text-field");
        titleField.setPromptText("Title");
        sourceTypeField.getStyleClass().add("text-field");
        sourceTypeField.setPromptText("Source type, for example text");
        tagsField.getStyleClass().add("text-field");
        tagsField.setPromptText("Tags, separated by commas");
        textField.getStyleClass().add("text-area");
        textField.setPromptText("Knowledge text");
        textField.setPrefRowCount(5);
        textField.setWrapText(true);
        preview.getStyleClass().add("text-area");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(12);

        knowledgeToggle.setToggleGroup(sourceGroup);
        conversationToggle.setToggleGroup(sourceGroup);
        knowledgeToggle.setSelected(true);
        sourceGroup.selectedToggleProperty().addListener(new SourceToggleListener());

        resultList.setCellFactory(new ResultCellFactory());
        resultList.getSelectionModel().selectedIndexProperty().addListener(
            new SelectionListener());

        pageNumber.getStyleClass().add("stat-value");
        Label pageCaption = new Label("Page");
        pageCaption.getStyleClass().add("stat-label");
        pagination.getChildren().add(previousButton);
        pagination.getChildren().add(new VBox(0, pageNumber, pageCaption));
        pagination.getChildren().add(nextButton);
        pagination.setVisible(false);
        pagination.setManaged(false);
        deleteButton.setVisible(false);
        deleteButton.setManaged(false);

        FocusSupport.install(searchButton, "Search the library");
        FocusSupport.install(addButton, "Add knowledge item");
        FocusSupport.install(previousButton, "Previous results page");
        FocusSupport.install(nextButton, "Next results page");
        FocusSupport.install(deleteButton, "Delete the selected knowledge item");
        this.formCard = new SectionCard("Add knowledge",
            "Saved items stay on this device and can be searched later.", form());
        showEmptyResults(noQuery);
        showEmptyPreview();
    }

    public Parent root() {
        HBox searchRow = new HBox(8, query, searchButton);
        HBox.setHgrow(query, Priority.ALWAYS);

        VBox resultContent = new VBox(8, status, resultArea, pagination);
        VBox.setVgrow(resultArea, Priority.ALWAYS);

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Library",
            "Keep important knowledge and find messages from your conversations.", null));
        page.getChildren().add(new HBox(8, knowledgeToggle, conversationToggle));
        page.getChildren().add(formCard);
        page.getChildren().add(new SectionCard("Search",
            "Search stored knowledge or indexed conversation messages.", searchRow));
        page.getChildren().add(new SectionCard("Results", null, resultContent));
        page.getChildren().add(new SectionCard("Preview",
            "Details for the selected result.", previewArea));

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        return scroll;
    }

    private GridPane form() {
        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHgrow(Priority.NEVER);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().add(labels);
        form.getColumnConstraints().add(fields);
        form.add(new Label("Title"), 0, 0);
        form.add(titleField, 1, 0);
        form.add(new Label("Source type"), 0, 1);
        form.add(sourceTypeField, 1, 1);
        form.add(new Label("Text"), 0, 2);
        form.add(textField, 1, 2);
        form.add(new Label("Tags"), 0, 3);
        form.add(tagsField, 1, 3);
        HBox actions = new HBox(8, addButton,
            Ui.button("Clear form", "ghost-button", new ClearHandler()));
        form.add(actions, 1, 4);
        return form;
    }

    private String readQuery() {
        String term = query.getText();
        if (term == null) {
            return "";
        }
        return term.trim();
    }

    private List<String> parseTags(String raw) {
        ArrayList<String> tags = new ArrayList<String>();
        if (raw == null) {
            return tags;
        }
        String[] parts = raw.split(",");
        for (int index = 0; index < parts.length; index++) {
            String tag = parts[index].trim();
            if (tag.length() > 0) {
                tags.add(tag);
            }
        }
        return tags;
    }

    private String formatTime(long millis) {
        if (millis <= 0) {
            return "unknown time";
        }
        return new Date(millis).toString();
    }

    private boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatus(status, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    private void runSearch() {
        String term = readQuery();
        if (conversationMode) {
            conversationOffset = 0;
            runConversationPage(0, term);
            return;
        }
        if (searchRunning) {
            Ui.setStatus(status, "A search is still running. Wait for it to finish.");
            return;
        }
        searchRunning = true;
        searchButton.setDisable(true);
        Ui.setStatus(status, "Loading knowledge in the background...");
        if (!submit(new LoadKnowledgeTask(term))) {
            finishSearch();
        }
    }

    /** Re-enables Search once a posted result has been applied. */
    private void finishSearch() {
        searchRunning = false;
        searchButton.setDisable(false);
    }

    private void runConversationPage(int offset, String term) {
        if (searchRunning) {
            Ui.setStatus(status, "A search is still running. Wait for it to finish.");
            return;
        }
        if (term.length() == 0) {
            results.clear();
            knowledgeItems.clear();
            searchHits.clear();
            showEmptyResults(noQuery);
            showEmptyPreview();
            Ui.setStatus(status, "Enter a search term.");
            return;
        }
        searchRunning = true;
        searchButton.setDisable(true);
        Ui.setStatus(status, "Searching conversations in the background...");
        if (!submit(new SearchConversationsTask(term, offset))) {
            finishSearch();
        }
    }

    // Database work stays here so it never runs on the JavaFX application thread.
    private void loadKnowledge(String term) {
        try {
            KnowledgeService knowledge = state.getKnowledge();
            List<KnowledgeItem> items;
            if (term.length() == 0) {
                items = knowledge.list(PAGE_SIZE, 0);
            } else {
                items = knowledge.search(term, PAGE_SIZE, 0);
            }
            Platform.runLater(new KnowledgePosted(items, null));
        } catch (Exception error) {
            Platform.runLater(new KnowledgePosted(new ArrayList<KnowledgeItem>(),
                error.getMessage()));
        }
    }

    private void showEmptyResults(EmptyState empty) {
        resultArea.getChildren().setAll(empty);
    }

    private void showEmptyPreview() {
        selectedKnowledge = null;
        deleteButton.setVisible(false);
        deleteButton.setManaged(false);
        previewArea.getChildren().setAll(noPreview);
    }

    private void showPreview() {
        int selected = resultList.getSelectionModel().getSelectedIndex();
        if (selected < 0) {
            showEmptyPreview();
            return;
        }
        if (conversationMode) {
            if (selected >= searchHits.size()) {
                showEmptyPreview();
                return;
            }
            selectedKnowledge = null;
            showHitPreview(searchHits.get(selected));
            return;
        }
        if (selected >= knowledgeItems.size()) {
            showEmptyPreview();
            return;
        }
        selectedKnowledge = knowledgeItems.get(selected);
        showKnowledgePreview(selectedKnowledge);
    }

    private void showKnowledgePreview(KnowledgeItem item) {
        VBox box = new VBox(8);
        Label heading = new Label(item.getTitle());
        heading.getStyleClass().add("list-title");
        Label meta = Ui.muted("Source: " + item.getSourceType() + "  -  saved "
            + formatTime(item.getCreatedAt()));
        HBox chips = new HBox(6);
        List<String> tags = item.getTags();
        for (int index = 0; index < tags.size(); index++) {
            chips.getChildren().add(Ui.chip(tags.get(index)));
        }
        preview.setText(item.getText());
        box.getChildren().add(heading);
        box.getChildren().add(meta);
        if (tags.size() > 0) {
            box.getChildren().add(chips);
        }
        box.getChildren().add(preview);
        box.getChildren().add(deleteButton);
        deleteButton.setVisible(true);
        deleteButton.setManaged(true);
        previewArea.getChildren().setAll(box);
    }

    private void showHitPreview(SearchHit hit) {
        VBox box = new VBox(8);
        Label heading = new Label(hit.getRole());
        heading.getStyleClass().add("list-title");
        Label meta = Ui.muted("Score " + String.format("%.3f", hit.getScore())
            + "  -  " + formatTime(hit.getCreatedAt()));
        preview.setText(hit.getSnippet());
        box.getChildren().add(heading);
        box.getChildren().add(meta);
        box.getChildren().add(preview);
        deleteButton.setVisible(false);
        deleteButton.setManaged(false);
        previewArea.getChildren().setAll(box);
    }

    private void switchMode() {
        conversationMode = (sourceGroup.getSelectedToggle() == conversationToggle);
        formCard.setVisible(!conversationMode);
        formCard.setManaged(!conversationMode);
        pagination.setVisible(conversationMode);
        pagination.setManaged(conversationMode);
        query.setPromptText(conversationMode
            ? "Search conversation messages"
            : "Filter knowledge by title or tag");
        conversationOffset = 0;
        results.clear();
        knowledgeItems.clear();
        searchHits.clear();
        resultList.getSelectionModel().clearSelection();
        showEmptyResults(noQuery);
        showEmptyPreview();
        finishSearch();
        pageNumber.setText("1");
        Ui.setStatus(status, conversationMode
            ? "Enter a term and select Search to query conversations."
            : "Enter a filter and select Search, or leave it blank to list all knowledge.");
    }

    private static class ResultRow {

        private final String title;
        private final String subtitle;
        private final String badge;

        ResultRow(String titleValue, String subtitleValue, String badgeValue) {
            this.title = titleValue;
            this.subtitle = subtitleValue;
            this.badge = badgeValue;
        }

        String getTitle() {
            return this.title;
        }

        String getSubtitle() {
            return this.subtitle;
        }

        String getBadge() {
            return this.badge;
        }
    }

    private class ResultCellFactory implements Callback<ListView<ResultRow>, ListCell<ResultRow>> {

        public ListCell<ResultRow> call(ListView<ResultRow> view) {
            return new ResultCell();
        }
    }

    private class ResultCell extends ListCell<ResultRow> {

        @Override
        protected void updateItem(ResultRow item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            VBox card = new VBox(4);
            card.getStyleClass().add("list-card");
            HBox top = new HBox(8);
            Label heading = new Label(item.getTitle());
            heading.getStyleClass().add("list-title");
            top.getChildren().add(heading);
            if (item.getBadge().length() > 0) {
                top.getChildren().add(Ui.chip(item.getBadge()));
                top.getChildren().add(Ui.spacer());
            }
            Label detail = new Label(item.getSubtitle());
            detail.getStyleClass().add("list-subtitle");
            detail.setWrapText(true);
            card.getChildren().add(top);
            card.getChildren().add(detail);
            setGraphic(card);
            setText(null);
        }
    }

    private class SearchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            runSearch();
        }
    }

    private class AddHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String title = titleField.getText();
            String text = textField.getText();
            if (title == null) {
                title = "";
            }
            if (text == null) {
                text = "";
            }
            if (title.trim().length() == 0 && text.trim().length() == 0) {
                Ui.setStatus(status, "Enter a title or some text first.");
                return;
            }
            String sourceType = sourceTypeField.getText();
            List<String> tags = parseTags(tagsField.getText());
            String term = readQuery();
            Ui.setStatus(status, "Adding knowledge in the background...");
            submit(new AddKnowledgeTask(title.trim(), sourceType, text, tags, term));
            titleField.clear();
            textField.clear();
            tagsField.clear();
        }
    }

    private class ClearHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            titleField.clear();
            sourceTypeField.clear();
            textField.clear();
            tagsField.clear();
        }
    }

    private class DeleteHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (selectedKnowledge == null) {
                return;
            }
            UUID id = selectedKnowledge.getId();
            String term = readQuery();
            Ui.setStatus(status, "Deleting knowledge in the background...");
            submit(new DeleteKnowledgeTask(id, term));
        }
    }

    private class PreviousHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            conversationOffset = Math.max(0, conversationOffset - PAGE_SIZE);
            runConversationPage(conversationOffset, readQuery());
        }
    }

    private class NextHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            conversationOffset = conversationOffset + PAGE_SIZE;
            runConversationPage(conversationOffset, readQuery());
        }
    }

    private class SourceToggleListener implements ChangeListener<Toggle> {
        public void changed(ObservableValue<? extends Toggle> source, Toggle oldValue,
                            Toggle newValue) {
            if (newValue != null) {
                switchMode();
            }
        }
    }

    private class SelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            showPreview();
        }
    }

    private class LoadKnowledgeTask implements Runnable {
        private final String term;

        LoadKnowledgeTask(String value) {
            this.term = value;
        }

        public void run() {
            loadKnowledge(term);
        }
    }

    private class AddKnowledgeTask implements Runnable {
        private final String title;
        private final String sourceType;
        private final String text;
        private final List<String> tags;
        private final String term;

        AddKnowledgeTask(String titleValue, String sourceValue, String textValue,
                         List<String> tagValues, String termValue) {
            this.title = titleValue;
            this.sourceType = sourceValue;
            this.text = textValue;
            this.tags = tagValues;
            this.term = termValue;
        }

        public void run() {
            try {
                // The form has no source id, so the service stores an empty value.
                state.getKnowledge().add(title, sourceType, "", text, tags);
                loadKnowledge(term);
            } catch (Exception error) {
                Platform.runLater(new SetStatusError("Could not add knowledge: "
                    + error.getMessage()));
            }
        }
    }

    private class DeleteKnowledgeTask implements Runnable {
        private final UUID id;
        private final String term;

        DeleteKnowledgeTask(UUID value, String termValue) {
            this.id = value;
            this.term = termValue;
        }

        public void run() {
            try {
                state.getKnowledge().delete(id);
                loadKnowledge(term);
            } catch (Exception error) {
                Platform.runLater(new SetStatusError("Could not delete knowledge: "
                    + error.getMessage()));
            }
        }
    }

    private class SearchConversationsTask implements Runnable {
        private final String term;
        private final int offset;

        SearchConversationsTask(String termValue, int offsetValue) {
            this.term = termValue;
            this.offset = offsetValue;
        }

        public void run() {
            try {
                SearchQuery searchQuery = new SearchQuery();
                searchQuery.setText(term);
                searchQuery.setLimit(PAGE_SIZE);
                searchQuery.setOffset(offset);
                SearchService search = state.getSearch();
                List<SearchHit> hits = search.search(searchQuery);
                Platform.runLater(new HitsPosted(hits, offset, null));
            } catch (Exception error) {
                Platform.runLater(new HitsPosted(new ArrayList<SearchHit>(), offset,
                    error.getMessage()));
            }
        }
    }

    private class KnowledgePosted implements Runnable {
        private final List<KnowledgeItem> items;
        private final String error;

        KnowledgePosted(List<KnowledgeItem> values, String errorValue) {
            this.items = values;
            this.error = errorValue;
        }

        public void run() {
            if (conversationMode) {
                return;
            }
            if (error != null) {
                finishSearch();
                Ui.setStatusError(status, "Could not load knowledge: " + error);
                return;
            }
            finishSearch();
            knowledgeItems.clear();
            knowledgeItems.addAll(items);
            results.clear();
            for (int index = 0; index < items.size(); index++) {
                KnowledgeItem item = items.get(index);
                String subtitle = item.getSourceType() + "  -  "
                    + formatTime(item.getCreatedAt());
                String badge = "";
                List<String> tags = item.getTags();
                if (tags.size() > 0) {
                    badge = tags.get(0);
                }
                results.add(new ResultRow(item.getTitle(), subtitle, badge));
            }
            resultList.getSelectionModel().clearSelection();
            showEmptyPreview();
            if (items.size() == 0) {
                showEmptyResults(noResults);
                Ui.setStatus(status, "No knowledge items found.");
            } else {
                resultArea.getChildren().setAll(resultList);
                Ui.setStatus(status, items.size() + " knowledge item(s).");
            }
        }
    }

    private class HitsPosted implements Runnable {
        private final List<SearchHit> hits;
        private final int offset;
        private final String error;

        HitsPosted(List<SearchHit> values, int offsetValue, String errorValue) {
            this.hits = values;
            this.offset = offsetValue;
            this.error = errorValue;
        }

        public void run() {
            if (!conversationMode) {
                return;
            }
            if (error != null) {
                finishSearch();
                Ui.setStatusError(status, "Search failed: " + error);
                return;
            }
            finishSearch();
            searchHits.clear();
            searchHits.addAll(hits);
            results.clear();
            for (int index = 0; index < hits.size(); index++) {
                SearchHit hit = hits.get(index);
                String subtitle = hit.getRole() + "  -  " + formatTime(hit.getCreatedAt());
                String badge = String.format("%.3f", hit.getScore());
                results.add(new ResultRow(hit.getSnippet(), subtitle, badge));
            }
            resultList.getSelectionModel().clearSelection();
            showEmptyPreview();
            if (hits.size() == 0) {
                showEmptyResults(noResults);
                Ui.setStatus(status, "No matches on this page.");
            } else {
                resultArea.getChildren().setAll(resultList);
                Ui.setStatus(status, hits.size() + " hit(s) on this page.");
            }
            pageNumber.setText(Integer.toString(offset / PAGE_SIZE + 1));
            previousButton.setDisable(offset == 0);
            nextButton.setDisable(hits.size() < PAGE_SIZE);
        }
    }

    private class SetStatus implements Runnable {
        private final String message;

        SetStatus(String value) {
            this.message = value;
        }

        public void run() {
            Ui.setStatus(status, message);
        }
    }

    private class SetStatusError implements Runnable {
        private final String message;

        SetStatusError(String value) {
            this.message = value;
        }

        public void run() {
            Ui.setStatusError(status, message);
        }
    }
}
