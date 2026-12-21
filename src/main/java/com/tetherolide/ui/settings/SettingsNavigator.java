package com.tetherolide.ui.settings;

import java.util.List;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The category rail and search field that together decide which settings rows show. */
final class SettingsNavigator {

    private final ListView<String> categoryList = new ListView<String>();
    private final TextField searchField = new TextField();
    private final HBox searchRow = new HBox();
    private final VBox nav = new VBox();
    private final ScrollPane contentScroll;
    private final List<SettingsGroup> groups;

    SettingsNavigator(List<SettingsGroup> groupsValue, ScrollPane contentScrollValue) {
        this.groups = groupsValue;
        this.contentScroll = contentScrollValue;
        nav.getStyleClass().add("settings-nav");
        Label caption = new Label("Categories");
        caption.getStyleClass().add("section-label");
        categoryList.getStyleClass().add("settings-category-list");
        categoryList.setAccessibleText("Settings categories");
        for (int index = 0; index < groups.size(); index++) {
            categoryList.getItems().add(groups.get(index).name());
        }
        categoryList.getSelectionModel().select(0);
        categoryList.getSelectionModel().selectedItemProperty().addListener(
            new CategoryListener());
        VBox.setVgrow(categoryList, Priority.ALWAYS);
        nav.getChildren().add(caption);
        nav.getChildren().add(categoryList);

        searchRow.getStyleClass().add("settings-search-row");
        searchField.getStyleClass().add("search-field");
        searchField.getStyleClass().add("settings-search");
        searchField.setPromptText("Search settings");
        searchField.setAccessibleText("Search settings by label or keyword");
        searchField.textProperty().addListener(new SearchListener());
        searchRow.getChildren().add(searchField);
        apply();
    }

    VBox navNode() {
        return nav;
    }

    HBox searchRow() {
        return searchRow;
    }

    /** Shows a row only when it matches the query and belongs to the selected category. */
    private void apply() {
        String query = searchField.getText();
        boolean searching = SettingsSearch.isActive(query);
        String selected = categoryList.getSelectionModel().getSelectedItem();
        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            SettingsGroup group = groups.get(groupIndex);
            boolean groupVisible = false;
            for (int rowIndex = 0; rowIndex < group.items().size(); rowIndex++) {
                PreferenceRow row = group.items().get(rowIndex);
                boolean matches = SettingsSearch.matches(query, row.haystack());
                boolean show = matches && (searching || group.name().equals(selected));
                row.node().setVisible(show);
                row.node().setManaged(show);
                if (show) {
                    groupVisible = true;
                }
            }
            group.container().setVisible(groupVisible);
            group.container().setManaged(groupVisible);
        }
    }

    private final class CategoryListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            contentScroll.setVvalue(0);
            apply();
        }
    }

    private final class SearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            apply();
        }
    }
}
