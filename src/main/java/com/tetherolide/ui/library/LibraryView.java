package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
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
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;

public class LibraryView {

    private final AppState state;
    private final TextField query = new TextField();
    private final ObservableList<String> results = FXCollections.observableArrayList();
    private final ListView<String> resultList = new ListView<String>(results);
    private final VBox resultArea = new VBox(8);
    private final VBox previewArea = new VBox(8);
    private final TextArea preview = new TextArea();
    private final Label status = Ui.muted("Indexed search over conversation history");
    private final ArrayList<ChatMessage> matches = new ArrayList<ChatMessage>();

    public LibraryView(AppState stateValue) {
        this.state = stateValue;
        query.getStyleClass().add("search-field");
        query.setPromptText("Search the knowledge library");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(12);
        resultList.getSelectionModel().selectedIndexProperty().addListener(new SelectionListener());
        showEmptyResults();
        showEmptyPreview();
    }

    public Parent root() {
        Button searchButton = Ui.button("Search", "primary-button", new SearchHandler());
        HBox searchRow = new HBox(8, query, searchButton);
        HBox.setHgrow(query, Priority.ALWAYS);
        SectionCard searchCard = new SectionCard("Search",
            "Full-text search across stored conversation messages",
            new VBox(8, searchRow));

        VBox resultContent = new VBox(8, status, resultArea);
        VBox.setVgrow(resultArea, Priority.ALWAYS);
        SectionCard resultsCard = new SectionCard("Results", null, resultContent);
        SectionCard previewCard = new SectionCard("Preview",
            "Full text of the selected message", previewArea);

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Library",
            "Find and revisit information from your conversation history.", null));
        page.getChildren().add(searchCard);
        page.getChildren().add(resultsCard);
        page.getChildren().add(previewCard);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        return scroll;
    }

    private void search() {
        String term = query.getText();
        if (term == null) {
            term = "";
        }
        matches.clear();
        results.clear();
        resultList.getSelectionModel().clearSelection();
        if (term.trim().length() == 0) {
            status.setText("Enter a search term");
            showEmptyResults();
            showEmptyPreview();
            return;
        }
        List<ChatMessage> found = state.getConversations().search(term, 200, 0);
        matches.addAll(found);
        for (int index = 0; index < found.size(); index++) {
            ChatMessage message = found.get(index);
            String body = message.getText();
            if (body == null) {
                body = "";
            }
            body = body.replace('\n', ' ');
            String snippet = body.length() > 140 ? body.substring(0, 140) : body;
            results.add(message.getRole() + ": " + snippet);
        }
        status.setText(found.size() + " results");
        resultArea.getChildren().clear();
        if (found.size() == 0) {
            resultArea.getChildren().add(new EmptyState("search", "No matches",
                "Try different keywords or a broader term."));
        } else {
            resultArea.getChildren().add(resultList);
        }
        showEmptyPreview();
    }

    private void showEmptyResults() {
        resultArea.getChildren().clear();
        resultArea.getChildren().add(new EmptyState("library", "Nothing searched yet",
            "Enter a query above and select Search to find stored messages."));
    }

    private void showEmptyPreview() {
        previewArea.getChildren().clear();
        previewArea.getChildren().add(new EmptyState("library", "No message selected",
            "Select a search result to read the full message here."));
    }

    private void showPreview() {
        int selected = resultList.getSelectionModel().getSelectedIndex();
        if (selected < 0 || selected >= matches.size()) {
            showEmptyPreview();
            return;
        }
        String body = matches.get(selected).getText();
        preview.setText(body == null ? "" : body);
        previewArea.getChildren().clear();
        previewArea.getChildren().add(preview);
    }

    private class SearchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            search();
        }
    }

    private class SelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            showPreview();
        }
    }
}
