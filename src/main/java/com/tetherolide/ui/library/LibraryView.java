package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import java.util.List;

/** Knowledge library: indexed search across stored conversations. */
public class LibraryView {

    private final AppState state;
    private final TextField query = new TextField();
    private final ObservableList<String> results = FXCollections.observableArrayList();
    private final ListView<String> resultList = new ListView<String>(results);
    private final TextArea preview = new TextArea();
    private final Label status = new Label("Indexed search over conversation history");

    public LibraryView(AppState stateValue) {
        this.state = stateValue;
        query.setPromptText("Search the knowledge library");
    }

    public Parent root() {
        BorderPane root = new BorderPane();
        Button search = new Button("Search");
        search.setOnAction(new SearchHandler());
        HBox top = new HBox(8, query, search);
        VBox left = new VBox(8, top, resultList, status);
        left.setPadding(new Insets(12));
        preview.setEditable(false);
        root.setLeft(left);
        root.setCenter(preview);
        return root;
    }

    private void search() {
        results.clear();
        List<ChatMessage> messages = state.getConversations().search(query.getText(), 200, 0);
        for (int index = 0; index < messages.size(); index++) {
            ChatMessage message = messages.get(index);
            String text = message.getText().replace('\n', ' ');
            results.add(message.getRole() + ": " + (text.length() > 140
                ? text.substring(0, 140) : text));
        }
        status.setText(messages.size() + " results");
    }

    private class SearchHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            search();
        }
    }
}
