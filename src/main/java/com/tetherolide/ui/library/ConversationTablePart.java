package com.tetherolide.ui.library;

import com.tetherolide.search.SearchHit;
import com.tetherolide.ui.components.EmptyState;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
import java.util.UUID;

/** The conversation search results table with its columns, row menu and selection wiring. */
final class ConversationTablePart {

    /** Message actions the table delegates back to the library view. */
    interface Host {
        void showConversation(SearchHit hit);

        void saveConversation();

        void hitSelected(SearchHit hit);
    }

    private final Host host;
    private final TableView<SearchHit> table = new TableView<SearchHit>();
    private final ObservableList<SearchHit> rows = FXCollections.observableArrayList();

    ConversationTablePart(Host host) {
        this.host = host;
        buildTable();
        buildColumns();
    }

    TableView<SearchHit> table() {
        return table;
    }

    ObservableList<SearchHit> rows() {
        return rows;
    }

    SearchHit findHit(UUID id) {
        for (int index = 0; index < rows.size(); index++) {
            if (id.equals(rows.get(index).getMessageId())) {
                return rows.get(index);
            }
        }
        // why: no loaded conversation hit has that id.
        return null;
    }

    private void buildTable() {
        table.setItems(rows);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new EmptyState("chat", "Search conversations",
            "Type a phrase to find matching messages."));
        table.setAccessibleText("Conversation search results");
        table.setOnKeyPressed(new OpenHitOnEnter());
        table.setRowFactory(new ConversationRowFactory());
        table.getSelectionModel().selectedItemProperty().addListener(
            new ConversationSelectionListener());
    }

    private void buildColumns() {
        TableColumn<SearchHit, String> resultColumn = conversationColumn("Message", 0);
        resultColumn.setPrefWidth(560);
        resultColumn.setMinWidth(230);
        TableColumn<SearchHit, String> roleColumn = conversationColumn("Role", 1);
        roleColumn.setPrefWidth(90);
        roleColumn.setMinWidth(70);
        TableColumn<SearchHit, String> dateColumn = conversationColumn("Date", 2);
        dateColumn.setPrefWidth(120);
        dateColumn.setMinWidth(95);
        table.getColumns().add(resultColumn);
        table.getColumns().add(roleColumn);
        table.getColumns().add(dateColumn);
    }

    private TableColumn<SearchHit, String> conversationColumn(String title, final int field) {
        TableColumn<SearchHit, String> column = new TableColumn<SearchHit, String>(title);
        column.setCellValueFactory(new Callback<
                TableColumn.CellDataFeatures<SearchHit, String>, ObservableValue<String>>() {
            public ObservableValue<String> call(
                    TableColumn.CellDataFeatures<SearchHit, String> cell) {
                SearchHit hit = cell.getValue();
                String value;
                if (field == 0) {
                    value = hit.getSnippet();
                } else if (field == 1) {
                    value = hit.getRole();
                } else {
                    value = LibraryText.formatDate(hit.getCreatedAt());
                }
                return new ReadOnlyStringWrapper(value);
            }
        });
        column.setCellFactory(new ConversationCellFactory());
        return column;
    }

    private final class ConversationCellFactory implements Callback<TableColumn<SearchHit, String>,
            TableCell<SearchHit, String>> {
        public TableCell<SearchHit, String> call(TableColumn<SearchHit, String> column) {
            return new ConversationCell();
        }
    }

    private final class ConversationCell extends TableCell<SearchHit, String> {
        @Override
        protected void updateItem(String value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || value == null || value.length() == 0) {
                setText(null);
                setAccessibleText("");
                return;
            }
            setText(value);
            setAccessibleText(value);
        }
    }

    private final class ConversationRowFactory implements Callback<TableView<SearchHit>,
            TableRow<SearchHit>> {
        public TableRow<SearchHit> call(TableView<SearchHit> table) {
            final TableRow<SearchHit> row = new TableRow<SearchHit>();
            row.setContextMenu(conversationMenu(row));
            row.setOnMouseClicked(new ConversationRowClickHandler(row));
            return row;
        }
    }

    private final class ConversationRowClickHandler implements EventHandler<MouseEvent> {
        private final TableRow<SearchHit> row;

        private ConversationRowClickHandler(TableRow<SearchHit> row) {
            this.row = row;
        }

        public void handle(MouseEvent event) {
            if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY
                    && event.getClickCount() == 2) {
                host.showConversation(row.getItem());
            }
        }
    }

    private final class ConversationSelectionListener implements ChangeListener<SearchHit> {
        public void changed(ObservableValue<? extends SearchHit> observable,
                            SearchHit oldItem, SearchHit newItem) {
            host.hitSelected(newItem);
        }
    }

    private ContextMenu conversationMenu(final TableRow<SearchHit> row) {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Open message");
        open.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                host.showConversation(row.getItem());
            }
        });
        MenuItem save = new MenuItem("Save to library");
        save.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                table.getSelectionModel().select(row.getItem());
                host.saveConversation();
            }
        });
        menu.getItems().setAll(open, save);
        menu.setOnShowing(new EventHandler<WindowEvent>() {
            public void handle(WindowEvent event) {
                if (row.isEmpty()) {
                    event.consume();
                }
            }
        });
        return menu;
    }

    private final class OpenHitOnEnter implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER) {
                SearchHit hit = table.getSelectionModel().getSelectedItem();
                if (hit != null) {
                    host.showConversation(hit);
                    event.consume();
                }
            }
        }
    }
}
