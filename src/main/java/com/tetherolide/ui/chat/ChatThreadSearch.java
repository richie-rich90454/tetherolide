package com.tetherolide.ui.chat;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import java.util.ArrayList;

/** Thread search: match bookkeeping, previous/next navigation and scroll-to-match. */
abstract class ChatThreadSearch extends ChatActions {

    class ThreadSearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            refreshThreadSearch();
        }
    }

    class PreviousMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(-1);
        }
    }

    class NextMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(1);
        }
    }

    void refreshThreadSearchIfActive() {
        String query = threadSearchField.getText();
        if (query != null && query.trim().length() > 0) {
            refreshThreadSearch();
        }
    }

    void refreshThreadSearch() {
        for (int index = 0; index < searchMatchNodes.size(); index++) {
            Node node = searchMatchNodes.get(index);
            node.getStyleClass().remove("focus-visible");
            node.getStyleClass().remove("thread-search-hit");
        }
        searchMatchNodes.clear();
        searchMatchIndex = 0;
        String query = threadSearchField.getText();
        ArrayList<String> texts = new ArrayList<String>();
        ArrayList<Node> nodes = new ArrayList<Node>();
        for (int index = 0; index < messages.getChildren().size(); index++) {
            Node child = messages.getChildren().get(index);
            Object data = child.getUserData();
            if (data instanceof String) {
                texts.add((String) data);
                nodes.add(child);
            }
        }
        ArrayList<Integer> matches = matchingTextIndexes(texts, query);
        for (int index = 0; index < matches.size(); index++) {
            searchMatchNodes.add(nodes.get(matches.get(index).intValue()));
        }
        String trimmed = query == null ? "" : query.trim();
        if (searchMatchNodes.size() == 0) {
            matchCountLabel.setText(trimmed.length() == 0 ? "" : "No matches");
            return;
        }
        showMatch();
    }

    void stepMatch(int delta) {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex + delta, searchMatchNodes.size());
        showMatch();
    }

    void showMatch() {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex, searchMatchNodes.size());
        for (int index = 0; index < searchMatchNodes.size(); index++) {
            Node node = searchMatchNodes.get(index);
            node.getStyleClass().remove("thread-search-hit");
            if (index == searchMatchIndex) {
                if (!node.getStyleClass().contains("focus-visible")) {
                    node.getStyleClass().add("focus-visible");
                }
                node.getStyleClass().add("thread-search-hit");
            } else {
                node.getStyleClass().remove("focus-visible");
            }
        }
        scrollToNode(searchMatchNodes.get(searchMatchIndex));
        matchCountLabel.setText((searchMatchIndex + 1) + " / " + searchMatchNodes.size());
    }

    void scrollToNode(Node node) {
        double contentHeight = messageScroll.getContent().getBoundsInLocal().getHeight();
        if (contentHeight <= 0) {
            return;
        }
        double value = node.getBoundsInParent().getMinY() / contentHeight;
        if (value < 0) {
            value = 0;
        } else if (value > 1) {
            value = 1;
        }
        boolean previous = adjustingScroll;
        adjustingScroll = true;
        try {
            messageScroll.setVvalue(value);
        } finally {
            adjustingScroll = previous;
        }
    }
}
