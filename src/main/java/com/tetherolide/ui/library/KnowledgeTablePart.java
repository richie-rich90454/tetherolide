package com.tetherolide.ui.library;

import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.EmptyState;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The knowledge entries table, its columns, cells, row menu and selection wiring. */
final class KnowledgeTablePart {

    /** Entry actions the table delegates back to the library view. */
    interface Host {
        void showKnowledge(KnowledgeItem item);

        void editItem(KnowledgeItem item);

        void favoriteItem(KnowledgeItem item);

        void archiveItem(KnowledgeItem item);

        void deleteItem(KnowledgeItem item);

        void knowledgeSelected(KnowledgeItem item);

        void sortBy(String key);
    }

    private final Host host;
    private final TableView<KnowledgeItem> table = new TableView<KnowledgeItem>();
    private final ObservableList<KnowledgeItem> rows = FXCollections.observableArrayList();
    private final Map<String, Label> sortIndicators = new HashMap<String, Label>();

    KnowledgeTablePart(Host host) {
        this.host = host;
        buildTable();
        buildColumns();
    }

    TableView<KnowledgeItem> table() {
        return table;
    }

    ObservableList<KnowledgeItem> rows() {
        return rows;
    }

    KnowledgeItem findRow(UUID id) {
        for (int index = 0; index < rows.size(); index++) {
            if (id.equals(rows.get(index).getId())) {
                return rows.get(index);
            }
        }
        // why: no loaded row has that id.
        return null;
    }

    List<KnowledgeItem> selectedItems() {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        items.addAll(table.getSelectionModel().getSelectedItems());
        return items;
    }

    void updateSortIndicator(String key, boolean ascending) {
        for (Map.Entry<String, Label> entry : sortIndicators.entrySet()) {
            entry.getValue().setText(LibraryText.sortIndicator(entry.getKey(), key, ascending));
        }
    }

    private void buildTable() {
        table.setItems(rows);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPlaceholder(new EmptyState("library", "No knowledge entries",
            "Nothing matches this view. Use Add to create an entry."));
        table.setAccessibleText("Knowledge entries");
        table.setOnKeyPressed(new TableKeyHandler());
        table.setRowFactory(new KnowledgeRowFactory());
        table.getSelectionModel().selectedItemProperty().addListener(
            new KnowledgeSelectionListener());
    }

    private void buildColumns() {
        TableColumn<KnowledgeItem, String> favoriteColumn = buildFavoriteColumn();
        TableColumn<KnowledgeItem, String> titleColumn =
            buildTextColumn("Title", 1, "title", 280, 160);
        TableColumn<KnowledgeItem, String> sourceColumn =
            buildTextColumn("Source", 2, "source", 110, 80);
        TableColumn<KnowledgeItem, String> tagsColumn = buildTagsColumn();
        TableColumn<KnowledgeItem, String> updatedColumn =
            buildTextColumn("Updated", 4, "updated", 112, 96);
        table.getColumns().add(favoriteColumn);
        table.getColumns().add(titleColumn);
        table.getColumns().add(sourceColumn);
        table.getColumns().add(tagsColumn);
        table.getColumns().add(updatedColumn);
    }

    private TableColumn<KnowledgeItem, String> buildFavoriteColumn() {
        TableColumn<KnowledgeItem, String> favoriteColumn = knowledgeColumn("", 0);
        favoriteColumn.setPrefWidth(42);
        favoriteColumn.setMinWidth(42);
        favoriteColumn.setMaxWidth(48);
        favoriteColumn.setSortable(false);
        favoriteColumn.setResizable(false);
        favoriteColumn.setGraphic(AppIcons.create("star"));
        favoriteColumn.setCellFactory(new FavoriteCellFactory());
        return favoriteColumn;
    }

    private TableColumn<KnowledgeItem, String> buildTextColumn(String title, final int field,
            final String sortKey, double preferredWidth, double minimumWidth) {
        TableColumn<KnowledgeItem, String> column = knowledgeColumn(title, field);
        column.setPrefWidth(preferredWidth);
        column.setMinWidth(minimumWidth);
        column.setSortable(false);
        column.setCellFactory(new TextCellFactory());
        attachSortHeader(column, title, sortKey);
        return column;
    }

    private TableColumn<KnowledgeItem, String> buildTagsColumn() {
        TableColumn<KnowledgeItem, String> tagsColumn = knowledgeColumn("Tags", 3);
        tagsColumn.setPrefWidth(150);
        tagsColumn.setMinWidth(100);
        tagsColumn.setSortable(false);
        tagsColumn.setCellFactory(new TagsCellFactory());
        return tagsColumn;
    }

    private void attachSortHeader(TableColumn<KnowledgeItem, String> column, String title,
                                  final String sortKey) {
        Label indicator = new Label("");
        indicator.getStyleClass().add("text-metadata");
        HBox header = new HBox(5, new Label(title), indicator);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setCursor(Cursor.HAND);
        header.setFocusTraversable(true);
        header.setAccessibleRole(AccessibleRole.BUTTON);
        FocusSupport.install(header, "Sort by " + title);
        header.setOnMouseClicked(new EventHandler<MouseEvent>() {
            public void handle(MouseEvent event) {
                host.sortBy(sortKey);
            }
        });
        header.setOnKeyPressed(new SortHeaderKeyHandler(sortKey));
        column.setText("");
        column.setGraphic(header);
        sortIndicators.put(sortKey, indicator);
    }

    private TableColumn<KnowledgeItem, String> knowledgeColumn(String title, final int field) {
        TableColumn<KnowledgeItem, String> column =
            new TableColumn<KnowledgeItem, String>(title);
        column.setCellValueFactory(new Callback<
                TableColumn.CellDataFeatures<KnowledgeItem, String>, ObservableValue<String>>() {
            public ObservableValue<String> call(
                    TableColumn.CellDataFeatures<KnowledgeItem, String> cell) {
                KnowledgeItem item = cell.getValue();
                String value;
                if (field == 0) {
                    // The favorite column renders star icons in its cell factory.
                    value = "";
                } else if (field == 1) {
                    value = item.getTitle();
                } else if (field == 2) {
                    value = item.getSourceType();
                } else if (field == 3) {
                    value = LibraryText.joinTags(item.getTags());
                } else {
                    value = LibraryText.formatDate(item.getUpdatedAt());
                }
                return new ReadOnlyStringWrapper(value);
            }
        });
        return column;
    }

    private final class KnowledgeRowFactory implements Callback<TableView<KnowledgeItem>,
            TableRow<KnowledgeItem>> {
        public TableRow<KnowledgeItem> call(TableView<KnowledgeItem> table) {
            final TableRow<KnowledgeItem> row = new TableRow<KnowledgeItem>();
            row.setContextMenu(knowledgeMenu(row));
            row.setOnMouseClicked(new KnowledgeRowClickHandler(row));
            return row;
        }
    }

    private final class KnowledgeRowClickHandler implements EventHandler<MouseEvent> {
        private final TableRow<KnowledgeItem> row;

        private KnowledgeRowClickHandler(TableRow<KnowledgeItem> row) {
            this.row = row;
        }

        public void handle(MouseEvent event) {
            if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY
                    && event.getClickCount() == 2) {
                host.showKnowledge(row.getItem());
            }
        }
    }

    private final class KnowledgeSelectionListener implements ChangeListener<KnowledgeItem> {
        public void changed(ObservableValue<? extends KnowledgeItem> observable,
                            KnowledgeItem oldItem, KnowledgeItem newItem) {
            host.knowledgeSelected(newItem);
        }
    }

    private final class FavoriteCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return new FavoriteCell();
        }
    }

    private final class FavoriteCell extends TableCell<KnowledgeItem, String> {
        private final Button favorite = new Button();
        private final Tooltip tooltip = new Tooltip();
        private final Node starIcon = AppIcons.create("star");
        private final Node filledStarIcon = AppIcons.create("star-filled");

        private FavoriteCell() {
            favorite.getStyleClass().add("library-favorite-button");
            favorite.setTooltip(tooltip);
            favorite.setOnAction(new EventHandler<ActionEvent>() {
                public void handle(ActionEvent event) {
                    KnowledgeItem item = getTableRow() == null
                        ? null : getTableRow().getItem();
                    if (item != null) {
                        host.favoriteItem(item);
                    }
                }
            });
            setAlignment(Pos.CENTER);
        }

        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                setGraphic(null);
                setText(null);
                setAccessibleText("");
                return;
            }
            KnowledgeItem item = getTableRow().getItem();
            boolean isFavorite = item.isFavorite();
            favorite.setGraphic(isFavorite ? filledStarIcon : starIcon);
            String name = (isFavorite ? "Remove from favorites: " : "Add to favorites: ")
                + item.getTitle();
            favorite.setAccessibleText(name);
            tooltip.setText(isFavorite ? "Remove from favorites" : "Add to favorites");
            setGraphic(favorite);
            setText(null);
            setAccessibleText(name);
        }
    }

    private final class TextCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return new TextCell();
        }
    }

    private final class TextCell extends TableCell<KnowledgeItem, String> {
        private final Tooltip tooltip = new Tooltip();

        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || value == null || value.length() == 0) {
                setText(null);
                setTooltip(null);
                setAccessibleText("");
                return;
            }
            setText(value);
            tooltip.setText(value);
            setTooltip(tooltip);
            setAccessibleText(value);
            setAlignment(Pos.CENTER_LEFT);
        }
    }

    private final class TagsCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return new TagsCell();
        }
    }

    private final class TagsCell extends TableCell<KnowledgeItem, String> {
        private final Tooltip tooltip = new Tooltip();

        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || value == null || value.length() == 0 || "—".equals(value)) {
                setText(null);
                setTooltip(null);
                setAccessibleText("");
                return;
            }
            setText(value);
            tooltip.setText(value);
            setTooltip(tooltip);
            setAccessibleText(value);
            if (!getStyleClass().contains("label-muted")) {
                getStyleClass().add("label-muted");
            }
        }
    }

    private ContextMenu knowledgeMenu(final TableRow<KnowledgeItem> row) {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Open entry");
        open.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.showKnowledge(row.getItem());
            }
        });
        MenuItem edit = new MenuItem("Edit entry");
        edit.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.editItem(row.getItem());
            }
        });
        MenuItem favorite = new MenuItem("Toggle favorite");
        favorite.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.favoriteItem(row.getItem());
            }
        });
        MenuItem archive = new MenuItem("Archive or restore");
        archive.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.archiveItem(row.getItem());
            }
        });
        MenuItem delete = new MenuItem("Delete");
        delete.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.deleteItem(row.getItem());
            }
        });
        menu.getItems().setAll(open, edit, favorite, archive,
            new javafx.scene.control.SeparatorMenuItem(), delete);
        menu.setOnShowing(new EventHandler<WindowEvent>() {
            public void handle(WindowEvent event) {
                if (row.isEmpty()) {
                    event.consume();
                }
            }
        });
        return menu;
    }

    private final class SortHeaderKeyHandler implements EventHandler<KeyEvent> {
        private final String sortKey;

        private SortHeaderKeyHandler(String key) {
            this.sortKey = key;
        }

        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                host.sortBy(sortKey);
                event.consume();
            }
        }
    }

    private final class TableKeyHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            KnowledgeItem item = table.getSelectionModel().getSelectedItem();
            if (item == null) {
                return;
            }
            if (event.getCode() == KeyCode.ENTER) {
                host.showKnowledge(item);
                event.consume();
            } else if (event.getCode() == KeyCode.F2) {
                host.editItem(item);
                event.consume();
            } else if (event.getCode() == KeyCode.DELETE) {
                host.deleteItem(item);
                event.consume();
            }
        }
    }
}
