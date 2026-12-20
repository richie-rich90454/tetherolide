package com.tetherolide.ui.library;

import com.tetherolide.knowledge.KnowledgeItem;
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
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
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
import java.util.List;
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
    }

    private final Host host;
    private final MenuButton sortChoice;
    private final TableView<KnowledgeItem> table = new TableView<KnowledgeItem>();
    private final ObservableList<KnowledgeItem> rows = FXCollections.observableArrayList();

    KnowledgeTablePart(Host host, MenuButton sortChoice) {
        this.host = host;
        this.sortChoice = sortChoice;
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

    private void buildTable() {
        table.setItems(rows);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new EmptyState("library", "No knowledge entries",
            "Nothing matches this view. Add an entry with the form above."));
        table.setAccessibleText("Knowledge entries");
        table.setOnKeyPressed(new OpenKnowledgeOnEnter());
        table.setRowFactory(new KnowledgeRowFactory());
        table.getSelectionModel().selectedItemProperty().addListener(
            new KnowledgeSelectionListener());
    }

    private void buildColumns() {
        TableColumn<KnowledgeItem, String> favoriteColumn = buildFavoriteColumn();
        TableColumn<KnowledgeItem, String> titleColumn = buildTitleColumn();
        TableColumn<KnowledgeItem, String> sourceColumn = knowledgeColumn("Source", 2);
        sourceColumn.setPrefWidth(105);
        sourceColumn.setMinWidth(78);
        sourceColumn.setSortable(false);
        sourceColumn.setCellFactory(new SourceCellFactory());
        TableColumn<KnowledgeItem, String> tagsColumn = knowledgeColumn("Tags", 3);
        tagsColumn.setPrefWidth(180);
        tagsColumn.setMinWidth(110);
        tagsColumn.setSortable(false);
        tagsColumn.setCellFactory(new TagsCellFactory());
        TableColumn<KnowledgeItem, String> updatedColumn = buildUpdatedColumn();
        TableColumn<KnowledgeItem, String> actionsColumn = buildActionsColumn();
        table.getColumns().add(favoriteColumn);
        table.getColumns().add(titleColumn);
        table.getColumns().add(sourceColumn);
        table.getColumns().add(tagsColumn);
        table.getColumns().add(updatedColumn);
        table.getColumns().add(actionsColumn);
    }

    private TableColumn<KnowledgeItem, String> buildFavoriteColumn() {
        TableColumn<KnowledgeItem, String> favoriteColumn = knowledgeColumn("", 0);
        favoriteColumn.setPrefWidth(42);
        favoriteColumn.setMinWidth(42);
        favoriteColumn.setMaxWidth(48);
        favoriteColumn.setSortable(false);
        favoriteColumn.setCellFactory(new FavoriteCellFactory());
        return favoriteColumn;
    }

    private TableColumn<KnowledgeItem, String> buildTitleColumn() {
        TableColumn<KnowledgeItem, String> titleColumn = knowledgeColumn("Title", 1);
        titleColumn.setPrefWidth(300);
        titleColumn.setMinWidth(160);
        titleColumn.setSortable(false);
        HBox titleHeader = new HBox(8, AppIcons.create("document"), new Label("Title"));
        titleHeader.setAlignment(Pos.CENTER_LEFT);
        titleColumn.setText("");
        titleColumn.setGraphic(titleHeader);
        titleColumn.setCellFactory(new TitleCellFactory());
        return titleColumn;
    }

    private TableColumn<KnowledgeItem, String> buildUpdatedColumn() {
        TableColumn<KnowledgeItem, String> updatedColumn = knowledgeColumn("Updated", 4);
        updatedColumn.setPrefWidth(125);
        updatedColumn.setMinWidth(100);
        updatedColumn.setSortable(false);
        HBox updatedHeader = new HBox(2, new Label("Updated"), sortChoice);
        updatedHeader.setAlignment(Pos.CENTER_LEFT);
        updatedColumn.setText("");
        updatedColumn.setGraphic(updatedHeader);
        return updatedColumn;
    }

    private TableColumn<KnowledgeItem, String> buildActionsColumn() {
        TableColumn<KnowledgeItem, String> actionsColumn =
            new TableColumn<KnowledgeItem, String>("");
        actionsColumn.setPrefWidth(42);
        actionsColumn.setMinWidth(38);
        actionsColumn.setMaxWidth(44);
        actionsColumn.setSortable(false);
        actionsColumn.setCellValueFactory(new Callback<
                TableColumn.CellDataFeatures<KnowledgeItem, String>, ObservableValue<String>>() {
            public ObservableValue<String> call(
                    TableColumn.CellDataFeatures<KnowledgeItem, String> cell) {
                return new ReadOnlyStringWrapper("");
            }
        });
        actionsColumn.setCellFactory(new ActionsCellFactory());
        return actionsColumn;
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
                    value = item.isFavorite() ? "★" : "☆";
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

    private TableCell<KnowledgeItem, String> tagCell(final String extraStyle) {
        return new TableCell<KnowledgeItem, String>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty || value == null || value.length() == 0) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label tag = new Label(value);
                tag.getStyleClass().addAll("library-tag", extraStyle);
                setGraphic(tag);
                setText(null);
                setTooltip(new Tooltip(value));
            }
        };
    }

    private TableCell<KnowledgeItem, String> tagsCell() {
        return new TableCell<KnowledgeItem, String>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty || value == null || value.length() == 0) {
                    setGraphic(null);
                    setText(null);
                    setTooltip(null);
                    return;
                }
                String[] tags = value.split(", ");
                HBox chips = new HBox(4);
                chips.setAlignment(Pos.CENTER_LEFT);
                int shown = Math.min(tags.length, 3);
                for (int index = 0; index < shown; index++) {
                    Label chip = new Label(tags[index]);
                    chip.getStyleClass().add("library-tag");
                    chips.getChildren().add(chip);
                }
                if (tags.length > shown) {
                    Label overflow = new Label("+" + (tags.length - shown));
                    overflow.getStyleClass().addAll("library-tag", "library-tag-overflow");
                    chips.getChildren().add(overflow);
                }
                setGraphic(chips);
                setText(null);
                setTooltip(new Tooltip(value));
            }
        };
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
        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            final KnowledgeItem item = getTableRow().getItem();
            Button favorite = new Button();
            favorite.setGraphic(AppIcons.create(item.isFavorite() ? "star-filled" : "star"));
            favorite.getStyleClass().add("library-favorite-button");
            favorite.setAccessibleText(item.isFavorite()
                ? "Remove from favorites" : "Add to favorites");
            favorite.setTooltip(new Tooltip(
                item.isFavorite() ? "Remove from favorites" : "Add to favorites"));
            favorite.setOnAction(new FavoriteButtonHandler(item));
            setGraphic(favorite);
            setText(null);
            setAlignment(Pos.CENTER);
        }
    }

    private final class FavoriteButtonHandler implements EventHandler<ActionEvent> {
        private final KnowledgeItem item;

        private FavoriteButtonHandler(KnowledgeItem item) {
            this.item = item;
        }

        public void handle(ActionEvent event) {
            host.favoriteItem(item);
        }
    }

    private final class TitleCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return new TitleCell();
        }
    }

    private final class TitleCell extends TableCell<KnowledgeItem, String> {
        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty) {
                setGraphic(null);
                setText(null);
            } else {
                Label title = new Label(value);
                title.getStyleClass().add("library-title-label");
                HBox content = new HBox(9, AppIcons.create("document"), title);
                content.setAlignment(Pos.CENTER_LEFT);
                setGraphic(content);
                setText(null);
            }
        }
    }

    private final class SourceCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return tagCell("library-source-tag");
        }
    }

    private final class TagsCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return tagsCell();
        }
    }

    private final class ActionsCellFactory implements Callback<TableColumn<KnowledgeItem, String>,
            TableCell<KnowledgeItem, String>> {
        public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
            return new ActionsCell();
        }
    }

    private final class ActionsCell extends TableCell<KnowledgeItem, String> {
        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty) {
                setGraphic(null);
                return;
            }
            Button more = new Button();
            more.setGraphic(AppIcons.create("more"));
            more.getStyleClass().add("library-row-action");
            more.setAccessibleText("Entry actions");
            more.setTooltip(new Tooltip("Entry actions"));
            more.setOnAction(new EventHandler<ActionEvent>() {
                public void handle(ActionEvent event) {
                    TableRow<KnowledgeItem> row = getTableRow();
                    if (row != null && !row.isEmpty()) {
                        knowledgeMenu(row).show(more, Side.BOTTOM, 0, 0);
                    }
                }
            });
            setGraphic(more);
            setText(null);
            setAlignment(Pos.CENTER);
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

    private final class OpenKnowledgeOnEnter implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER) {
                KnowledgeItem item = table.getSelectionModel().getSelectedItem();
                if (item != null) {
                    host.showKnowledge(item);
                    event.consume();
                }
            }
        }
    }
}
