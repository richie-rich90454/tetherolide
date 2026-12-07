package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeExporter;
import com.tetherolide.knowledge.KnowledgeImporter;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.knowledge.KnowledgePage;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ListChangeListener;
import javafx.scene.effect.ColorAdjust;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Knowledge workspace for saved material and indexed conversation messages. */
public final class LibraryView {

    private static final int PAGE_SIZE = 25;
    private static final int KNOWLEDGE_PAGE_SIZE = 4000;
    private static final KeyCombination SEARCH_SHORTCUT =
        KeyCombination.keyCombination("CTRL+K");
    private static final KeyCombination SEARCH_META_SHORTCUT =
        KeyCombination.keyCombination("META+K");

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final KnowledgeImporter importer = new KnowledgeImporter();
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("library"), new ThreadPoolExecutor.AbortPolicy());
    private final BorderPane root = new BorderPane();
    private final VBox libraryNavigation = new VBox(4);
    private final VBox tagNavigation = new VBox(3);
    private final VBox collectionNavigation = new VBox(3);
    private Button libraryHomeButton;
    private Button allItemsNavButton;
    private Button favoritesNavButton;
    private Button tagsNavButton;
    private Button collectionsNavButton;
    private Button archivedNavButton;
    private MenuButton narrowFilterChoice;
    private MenuButton bulkChoice;
    private List<KnowledgeCollection> currentCollections = new ArrayList<KnowledgeCollection>();
    private boolean collectionsExpanded;
    private UUID selectedCollection;
    private final VBox mainWorkspace = new VBox(14);
    private final VBox rightRail = new VBox(12);
    private final HBox columns = new HBox(16);
    private SectionCard formCard;
    private Button newItemButton;
    private HBox searchControl;
    private final TextField queryField = new TextField();
    private final TextField titleField = new TextField();
    private final ComboBox<String> sourceField = new ComboBox<String>();
    private final TextField tagsField = new TextField();
    private final TextArea contentField = new TextArea();
    private final Label status = Ui.status("");
    private final Label pageStatus = Ui.muted("");
    private final Label totalValue = new Label("—");
    private final Label favoriteValue = new Label("—");
    private final Label tagValue = new Label("—");
    private final Button saveButton = libraryButton("Save", "primary-button", "save");
    private final Button clearButton = libraryButton("Clear", "ghost-button", "clear");
    private final Button previousButton = libraryButton("Previous", "subtle-button", "previous");
    private final Button nextButton = libraryButton("Next", "subtle-button", "next");
    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton itemsTab = new ToggleButton("All items");
    private final ToggleButton conversationsTab = new ToggleButton("Conversations");
    private final MenuButton sortChoice = new MenuButton();
    private boolean oldestFirst;
    private final TableView<KnowledgeItem> knowledgeTable = new TableView<KnowledgeItem>();
    private final TableView<SearchHit> conversationTable = new TableView<SearchHit>();
    private final ObservableList<KnowledgeItem> knowledgeRows =
        FXCollections.observableArrayList();
    private final ObservableList<SearchHit> conversationRows =
        FXCollections.observableArrayList();
    private final StackPane tableStack = new StackPane();
    private final ImageView branchImage = new ImageView();
    private final ImageView mountainImage = new ImageView();
    private boolean tagsExpanded;
    private boolean conversationMode;
    private boolean favoritesOnly;
    private boolean archivedOnly;
    private String selectedTag;
    private int offset;
    private int currentResultCount;
    private boolean requestRunning;
    private boolean pendingRefresh;
    private KnowledgeItem selectedKnowledge;
    private SearchHit selectedHit;
    private boolean editing;
    private String activeFilter = "All items";
    private String activeSort = "updated";
    private String activeSortLabel = "Recently updated";
    private Scene shortcutScene;
    private Runnable previousShortcut;
    private Runnable previousMetaShortcut;
    private final ListChangeListener<String> themeStylesheetListener =
        new ListChangeListener<String>() {
            public void onChanged(ListChangeListener.Change<? extends String> change) {
                applyArtworkTheme();
            }
        };
    private final Runnable searchAccelerator = new Runnable() {
        public void run() {
            queryField.requestFocus();
            queryField.selectAll();
        }
    };

    public LibraryView(AppState stateValue) {
        this.state = stateValue;
        this.collections = new KnowledgeCollectionRepository(stateValue.getDatabase());
        buildControls();
        buildTables();
        buildWorkspace();
        root.getStyleClass().add("library-root");
        root.setCenter(columns);
        columns.getStyleClass().add("library-columns");
        columns.getChildren().add(mainWorkspace);
        columns.getChildren().add(rightRail);
        HBox.setHgrow(mainWorkspace, Priority.ALWAYS);
        HBox.setHgrow(rightRail, Priority.NEVER);
        mainWorkspace.setMinWidth(0);
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new ShortcutSceneListener());
        root.setPadding(new Insets(22, 26, 24, 26));
        root.setLeft(buildSidebar());
        BorderPane.setMargin(root.getLeft(), new Insets(0, 20, 0, 0));
        refresh();
    }

    public Parent root() {
        return root;
    }

    private Button libraryButton(String text, String style, String command) {
        Button button = new Button(text);
        button.getStyleClass().add(style);
        button.setOnAction(action(command));
        return button;
    }

    private EventHandler<ActionEvent> action(final String command) {
        return new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                runAction(command);
            }
        };
    }

    private void runAction(String command) {
        if ("save".equals(command)) {
            saveForm();
        } else if ("refresh".equals(command)) {
            refresh();
        } else if ("clear".equals(command)) {
            clearForm();
        } else if ("previous".equals(command)) {
            changePage(-1);
        } else if ("next".equals(command)) {
            changePage(1);
        } else if ("edit".equals(command)) {
            editSelected();
        } else if ("favorite".equals(command)) {
            toggleFavorite();
        } else if ("archive".equals(command)) {
            toggleArchive();
        } else if ("delete".equals(command)) {
            deleteSelected();
        } else if ("save-conversation".equals(command)) {
            saveConversationHit();
        } else if ("items".equals(command)) {
            setConversationMode(false);
        } else if ("conversations".equals(command)) {
            setConversationMode(true);
        } else if ("add".equals(command)) {
            clearForm();
            titleField.requestFocus();
        } else if ("import".equals(command)) {
            importFiles();
        } else if ("conversation-action".equals(command)) {
            setConversationMode(true);
            queryField.requestFocus();
        } else if ("export".equals(command)) {
            exportLibrary();
        } else if ("bulk-delete".equals(command)) {
            bulkDelete();
        } else if ("bulk-archive".equals(command)) {
            bulkArchive(true);
        } else if ("bulk-restore".equals(command)) {
            bulkArchive(false);
        } else if ("bulk-tag".equals(command)) {
            bulkTag();
        } else if ("bulk-collection".equals(command)) {
            bulkAddToCollection();
        } else if ("bulk-remove-collection".equals(command)) {
            bulkRemoveFromCollection();
        }
    }

    private void buildControls() {
        queryField.getStyleClass().add("search-field");
        queryField.setPromptText("Search by title, tag, or content");
        queryField.setOnAction(action("refresh"));
        queryField.setAccessibleText("Search saved knowledge and conversations");
        titleField.setPromptText("A concise title");
        titleField.setAccessibleText("Knowledge entry title");
        sourceField.setEditable(true);
        sourceField.setAccessibleText("Knowledge entry source");
        sourceField.getItems().setAll("text", "notes", "article", "book", "conversation",
            "markdown", "import");
        sourceField.setPromptText("e.g. book, article, notes");
        sourceField.getEditor().setPromptText("e.g. book, article, notes");
        contentField.setPromptText("Write your knowledge here...");
        contentField.setAccessibleText("Knowledge entry content");
        contentField.setWrapText(true);
        contentField.setPrefRowCount(4);
        tagsField.setPromptText("Add tags, separated by commas");
        tagsField.setAccessibleText("Knowledge entry tags");
        itemsTab.setToggleGroup(modeGroup);
        conversationsTab.setToggleGroup(modeGroup);
        itemsTab.setSelected(true);
        itemsTab.getStyleClass().add("library-tab");
        conversationsTab.getStyleClass().add("library-tab");
        itemsTab.setOnAction(action("items"));
        conversationsTab.setOnAction(action("conversations"));
        sortChoice.getItems().setAll(sortItem("Recently updated", "updated"),
            sortItem("Title A–Z", "title"), sortItem("Source A–Z", "source"),
            sortItem("Created", "created"), new javafx.scene.control.SeparatorMenuItem(),
            sortDirectionItem("Newest first", false), sortDirectionItem("Oldest first", true));
        sortChoice.getStyleClass().add("library-sort-choice");
        sortChoice.setPrefWidth(112);
        narrowFilterChoice = new MenuButton("Filter");
        narrowFilterChoice.getStyleClass().addAll("library-filter-choice", "library-narrow-filter");
        narrowFilterChoice.setVisible(false);
        narrowFilterChoice.setManaged(false);
        FocusSupport.install(queryField, "Search saved knowledge and conversations");
        FocusSupport.install(sortChoice, "Sort knowledge entries");
        FocusSupport.install(narrowFilterChoice, "Filter knowledge entries");
        FocusSupport.install(saveButton, "Save the knowledge entry");
        FocusSupport.install(clearButton, "Clear the knowledge form");
        FocusSupport.install(previousButton, "Previous page of results");
        FocusSupport.install(nextButton, "Next page of results");
    }

    private void buildTables() {
        buildKnowledgeTable();
        buildKnowledgeColumns();
        buildConversationTable();
        tableStack.getChildren().setAll(knowledgeTable);
        VBox.setVgrow(tableStack, Priority.ALWAYS);
    }

    private void buildKnowledgeTable() {
        knowledgeTable.setItems(knowledgeRows);
        knowledgeTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        knowledgeTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        knowledgeTable.setPlaceholder(new Label("No knowledge entries match this view."));
        knowledgeTable.setAccessibleText("Knowledge entries");
        knowledgeTable.setOnKeyPressed(new OpenKnowledgeOnEnter());
        knowledgeTable.setRowFactory(new KnowledgeRowFactory());
        knowledgeTable.getSelectionModel().selectedItemProperty().addListener(
            new KnowledgeSelectionListener());
    }

    private void buildKnowledgeColumns() {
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
        knowledgeTable.getColumns().add(favoriteColumn);
        knowledgeTable.getColumns().add(titleColumn);
        knowledgeTable.getColumns().add(sourceColumn);
        knowledgeTable.getColumns().add(tagsColumn);
        knowledgeTable.getColumns().add(updatedColumn);
        knowledgeTable.getColumns().add(actionsColumn);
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

    private void buildConversationTable() {
        conversationTable.setItems(conversationRows);
        conversationTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        conversationTable.setPlaceholder(
            new Label("Search a phrase to find conversation messages."));
        conversationTable.setAccessibleText("Conversation search results");
        conversationTable.setOnKeyPressed(new OpenHitOnEnter());
        conversationTable.setRowFactory(new ConversationRowFactory());
        conversationTable.getSelectionModel().selectedItemProperty().addListener(
            new ConversationSelectionListener());
        TableColumn<SearchHit, String> resultColumn = conversationColumn("Message", 0);
        resultColumn.setPrefWidth(560);
        resultColumn.setMinWidth(230);
        TableColumn<SearchHit, String> roleColumn = conversationColumn("Role", 1);
        roleColumn.setPrefWidth(90);
        roleColumn.setMinWidth(70);
        TableColumn<SearchHit, String> dateColumn = conversationColumn("Date", 2);
        dateColumn.setPrefWidth(120);
        dateColumn.setMinWidth(95);
        conversationTable.getColumns().add(resultColumn);
        conversationTable.getColumns().add(roleColumn);
        conversationTable.getColumns().add(dateColumn);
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
                showKnowledge(row.getItem());
            }
        }
    }

    private final class KnowledgeSelectionListener implements ChangeListener<KnowledgeItem> {
        public void changed(ObservableValue<? extends KnowledgeItem> observable,
                            KnowledgeItem oldItem, KnowledgeItem newItem) {
            selectedKnowledge = newItem;
            selectedHit = null;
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
            favorite.setTooltip(new javafx.scene.control.Tooltip(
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
            selectedKnowledge = item;
            knowledgeTable.getSelectionModel().select(item);
            toggleFavorite();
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
            more.setTooltip(new javafx.scene.control.Tooltip("Entry actions"));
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
                showConversation(row.getItem());
            }
        }
    }

    private final class ConversationSelectionListener implements ChangeListener<SearchHit> {
        public void changed(ObservableValue<? extends SearchHit> observable,
                            SearchHit oldItem, SearchHit newItem) {
            selectedHit = newItem;
            selectedKnowledge = null;
        }
    }

    private MenuItem commandItem(String label, final String command) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(action(command));
        return item;
    }

    private MenuItem sortItem(String label, final String sortKey) {
        final String displayedLabel = label;
        MenuItem item = new MenuItem(displayedLabel);
        item.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                activeSort = sortKey;
                activeSortLabel = displayedLabel;
                sortChoice.setTooltip(new javafx.scene.control.Tooltip(
                    "Sort by " + activeSortLabel));
                sortChoice.setAccessibleText("Sort by " + activeSortLabel);
                offset = 0;
                refresh();
            }
        });
        return item;
    }

    private MenuItem sortDirectionItem(String label, final boolean ascending) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                oldestFirst = ascending;
                offset = 0;
                refresh();
            }
        });
        return item;
    }

    private MenuItem filterItem(String label, final String filter, final boolean favoriteOnly,
                                final boolean archiveOnly, final String tag) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                applyFilter(filter, favoriteOnly, archiveOnly, tag);
            }
        });
        return item;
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
                    value = joinTags(item.getTags());
                } else {
                    value = formatDate(item.getUpdatedAt());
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
                setTooltip(new javafx.scene.control.Tooltip(value));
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
                setTooltip(new javafx.scene.control.Tooltip(value));
            }
        };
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
                    value = formatDate(hit.getCreatedAt());
                }
                return new ReadOnlyStringWrapper(value);
            }
        });
        return column;
    }

    private Parent buildSidebar() {
        buildSidebarButtons();
        libraryNavigation.getChildren().setAll(allItemsNavButton, favoritesNavButton,
            tagsNavButton, collectionsNavButton, archivedNavButton);
        tagNavigation.setVisible(false);
        tagNavigation.setManaged(false);
        collectionNavigation.setVisible(false);
        collectionNavigation.setManaged(false);
        return buildSidebarContainer();
    }

    private void buildSidebarButtons() {
        libraryHomeButton = sidebarButton("Library", "library", new Runnable() {
            public void run() {
                applyFilter("All items", false, false, null);
            }
        });
        libraryHomeButton.getStyleClass().addAll("library-home", "active");
        allItemsNavButton = sidebarButton("All items", "library", new Runnable() {
            public void run() {
                applyFilter("All items", false, false, null);
            }
        });
        favoritesNavButton = sidebarButton("Favorites", "star", new Runnable() {
            public void run() {
                applyFilter("Favorites", true, false, null);
            }
        });
        archivedNavButton = sidebarButton("Archived", "archive", new Runnable() {
            public void run() {
                applyFilter("Archived", false, true, null);
            }
        });
        tagsNavButton = sidebarButton("Tags", "tag", new Runnable() {
            public void run() {
                tagsExpanded = !tagsExpanded;
                tagNavigation.setVisible(tagsExpanded);
                tagNavigation.setManaged(tagsExpanded);
                updateSidebarSelection();
            }
        });
        collectionsNavButton = sidebarButton("Collections", "folder", new Runnable() {
            public void run() {
                collectionsExpanded = !collectionsExpanded;
                collectionNavigation.setVisible(collectionsExpanded);
                collectionNavigation.setManaged(collectionsExpanded);
                updateSidebarSelection();
            }
        });
    }

    private Parent buildSidebarContainer() {
        Image mountain = new Image(getClass().getResource("/images/library-mountains.png")
            .toExternalForm());
        mountainImage.setImage(mountain);
        mountainImage.setFitWidth(180);
        mountainImage.setFitHeight(100);
        mountainImage.setPreserveRatio(true);
        mountainImage.getStyleClass().add("library-mountain-art");
        VBox navBody = new VBox(8, libraryHomeButton, libraryNavigation, tagNavigation,
            collectionNavigation);
        navBody.getStyleClass().add("library-sidebar-inner");
        navBody.setPadding(new Insets(0, 8, 8, 0));
        navBody.setMinWidth(168);
        navBody.setPrefWidth(188);
        ScrollPane scroll = new ScrollPane(navBody);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("library-sidebar-scroll");
        scroll.setMinWidth(168);
        scroll.setPrefWidth(188);
        BorderPane sidebar = new BorderPane();
        sidebar.setCenter(scroll);
        sidebar.setBottom(mountainImage);
        BorderPane.setAlignment(mountainImage, Pos.CENTER);
        BorderPane.setMargin(mountainImage, new Insets(8, 6, 8, 0));
        sidebar.getStyleClass().add("library-sidebar");
        sidebar.setMinWidth(168);
        sidebar.setPrefWidth(188);
        return sidebar;
    }

    private Button sidebarButton(String name, String icon, Runnable action) {
        Button button = new Button(name, AppIcons.create(icon));
        button.getStyleClass().add("library-nav-item");
        button.setUserData(name);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                action.run();
            }
        });
        return button;
    }

    private void buildWorkspace() {
        StackPane headerComposition = buildHeaderComposition();
        HBox toolbar = buildWorkspaceToolbar();
        formCard = new SectionCard("Add knowledge", null, buildForm(),
            AppIcons.create("document"));
        formCard.getStyleClass().add("library-form-card");
        VBox results = buildWorkspaceResults();
        mainWorkspace.getChildren().setAll(headerComposition, toolbar, formCard, results);
        VBox.setVgrow(results, Priority.ALWAYS);
        buildRightRail();
    }

    private StackPane buildHeaderComposition() {
        PageHeader header = new PageHeader("Knowledge Library",
            "Capture, organize, and reuse important knowledge across your work.", null);
        header.setPadding(new Insets(0, 0, 12, 0));
        branchImage.setImage(new Image(getClass().getResource("/images/library-branch.png")
            .toExternalForm()));
        branchImage.setFitWidth(230);
        branchImage.setFitHeight(78);
        branchImage.setPreserveRatio(true);
        branchImage.getStyleClass().add("library-branch-art");
        StackPane headerComposition = new StackPane(header, branchImage);
        headerComposition.getStyleClass().add("library-header");
        headerComposition.setMinHeight(72);
        StackPane.setAlignment(header, Pos.CENTER_LEFT);
        StackPane.setAlignment(branchImage, Pos.TOP_RIGHT);
        return headerComposition;
    }

    private HBox buildWorkspaceToolbar() {
        Label shortcut = new Label("Ctrl K");
        shortcut.getStyleClass().add("library-search-shortcut");
        shortcut.setAccessibleText("Keyboard shortcut: Ctrl K");
        searchControl = new HBox(8, AppIcons.create("search"), queryField, shortcut);
        searchControl.getStyleClass().add("library-search-control");
        searchControl.setAlignment(Pos.CENTER_LEFT);
        queryField.getStyleClass().add("library-search-input");
        queryField.setPrefWidth(300);
        queryField.setMinWidth(90);
        itemsTab.setMinWidth(76);
        conversationsTab.setMinWidth(112);
        newItemButton = libraryButton("Add", "primary-button", "add");
        newItemButton.setGraphic(AppIcons.create("plus"));
        newItemButton.setMinWidth(78);
        newItemButton.setAccessibleText("Add knowledge");
        bulkChoice = new MenuButton("Bulk");
        bulkChoice.getStyleClass().add("library-filter-choice");
        bulkChoice.getItems().setAll(
            commandItem("Add to collection", "bulk-collection"),
            commandItem("Remove from collection", "bulk-remove-collection"),
            commandItem("Add tag", "bulk-tag"),
            new javafx.scene.control.SeparatorMenuItem(),
            commandItem("Archive selected", "bulk-archive"),
            commandItem("Restore selected", "bulk-restore"),
            new javafx.scene.control.SeparatorMenuItem(),
            commandItem("Delete selected", "bulk-delete"));
        FocusSupport.install(bulkChoice, "Actions for selected entries");
        searchControl.setMinWidth(195);
        HBox toolbar = new HBox(9, narrowFilterChoice, itemsTab, conversationsTab, bulkChoice,
            Ui.spacer(), searchControl, newItemButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(searchControl, Priority.ALWAYS);
        return toolbar;
    }

    private VBox buildWorkspaceResults() {
        HBox paging = new HBox(10, pageStatus, Ui.spacer(), previousButton, nextButton);
        paging.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("library-status");
        status.setAccessibleRole(AccessibleRole.TEXT);
        pageStatus.setAccessibleRole(AccessibleRole.TEXT);
        status.setVisible(false);
        status.setManaged(false);
        VBox results = new VBox(8, tableStack, paging, status);
        results.getStyleClass().add("library-results");
        VBox.setVgrow(tableStack, Priority.ALWAYS);
        return results;
    }

    private Parent buildForm() {
        GridPane fields = new GridPane();
        fields.setHgap(14);
        fields.setVgap(8);
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(62);
        labelColumn.setMaxWidth(62);
        ColumnConstraints titleColumn = new ColumnConstraints();
        titleColumn.setPrefWidth(320);
        titleColumn.setHgrow(Priority.ALWAYS);
        ColumnConstraints sourceColumn = new ColumnConstraints();
        sourceColumn.setMinWidth(62);
        sourceColumn.setMaxWidth(62);
        ColumnConstraints sourceValueColumn = new ColumnConstraints();
        sourceValueColumn.setPrefWidth(250);
        sourceValueColumn.setHgrow(Priority.ALWAYS);
        fields.getColumnConstraints().setAll(labelColumn, titleColumn,
            sourceColumn, sourceValueColumn);
        fields.add(fieldLabel("Title", titleField), 0, 0);
        fields.add(titleField, 1, 0);
        fields.add(fieldLabel("Source", sourceField), 2, 0);
        fields.add(sourceField, 3, 0);

        GridPane body = new GridPane();
        body.setHgap(14);
        body.setVgap(9);
        ColumnConstraints bodyLabel = new ColumnConstraints();
        bodyLabel.setMinWidth(62);
        ColumnConstraints bodyField = new ColumnConstraints();
        bodyField.setHgrow(Priority.ALWAYS);
        body.getColumnConstraints().setAll(bodyLabel, bodyField);
        contentField.setPrefHeight(126);
        body.add(fieldLabel("Content", contentField), 0, 0);
        body.add(contentField, 1, 0);
        body.add(fieldLabel("Tags", tagsField), 0, 1);
        body.add(tagsField, 1, 1);
        GridPane.setHgrow(contentField, Priority.ALWAYS);
        GridPane.setHgrow(tagsField, Priority.ALWAYS);
        GridPane.setVgrow(contentField, Priority.ALWAYS);
        HBox formActions = new HBox(8, Ui.spacer(), clearButton, saveButton);
        formActions.setAlignment(Pos.CENTER_RIGHT);
        VBox form = new VBox(9, fields, body, formActions);
        form.getStyleClass().add("library-form");
        return form;
    }

    private Label fieldLabel(String text, javafx.scene.Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("library-field-label");
        label.setLabelFor(control);
        return label;
    }

    private void buildRightRail() {
        Button importButton = actionButton("Import files", "folder", action("import"));
        Button fromConversationButton = actionButton("From conversation", "chat",
            action("conversation-action"));
        Button exportButton = actionButton("Export library", "export", action("export"));
        VBox quickActions = new VBox(2, importButton, fromConversationButton, exportButton);
        SectionCard actionsCard = new SectionCard("Quick actions", null, quickActions,
            AppIcons.create("models"));
        actionsCard.getStyleClass().add("library-rail-card");

        HBox stats = new HBox(0, statistic("Items", totalValue), statisticSeparator(),
            statistic("Favorites", favoriteValue), statisticSeparator(),
            statistic("Tags", tagValue));
        stats.setAlignment(Pos.CENTER);
        stats.getStyleClass().add("library-statistics");
        SectionCard statsCard = new SectionCard("Stats", null, stats,
            AppIcons.create("usage"));
        statsCard.getStyleClass().add("library-rail-card");

        rightRail.getChildren().setAll(actionsCard, statsCard);
        rightRail.setPrefWidth(296);
        rightRail.setMinWidth(280);
        rightRail.setMaxWidth(310);
    }

    private Button actionButton(String title, String icon,
                                javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(title, AppIcons.create(icon));
        button.getStyleClass().add("library-action-row");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(handler);
        return button;
    }

    private VBox statistic(String label, Label value) {
        value.getStyleClass().add("library-stat-value");
        Label caption = new Label(label);
        caption.getStyleClass().add("library-stat-label");
        VBox box = new VBox(2, value, caption);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("library-stat");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private Line statisticSeparator() {
        Line separator = new Line(0, 0, 0, 30);
        separator.setStrokeWidth(1);
        separator.getStyleClass().add("library-stat-separator");
        return separator;
    }

    private void applyFilter(String filter, boolean favoriteOnly, boolean archiveOnly,
                             String tag) {
        selectedCollection = null;
        applyFilterInternal(filter, favoriteOnly, archiveOnly, tag);
    }

    private void applyCollectionFilter(KnowledgeCollection collection) {
        selectedCollection = collection.getId();
        applyFilterInternal(collection.getName(), false, false, null);
    }

    private void applyFilterInternal(String filter, boolean favoriteOnly, boolean archiveOnly,
                                     String tag) {
        conversationMode = false;
        itemsTab.setSelected(true);
        conversationsTab.setSelected(false);
        tableStack.getChildren().setAll(knowledgeTable);
        sortChoice.setDisable(false);
        narrowFilterChoice.setDisable(false);
        bulkChoice.setDisable(false);
        formCard.setVisible(true);
        formCard.setManaged(true);
        newItemButton.setVisible(true);
        newItemButton.setManaged(true);
        selectedKnowledge = null;
        selectedHit = null;
        favoritesOnly = favoriteOnly;
        archivedOnly = archiveOnly;
        selectedTag = tag;
        activeFilter = filter;
        narrowFilterChoice.setText("All items".equals(filter) ? "Filter" : filter);
        offset = 0;
        updateSidebarSelection();
        refresh();
    }

    private void updateSidebarSelection() {
        for (javafx.scene.Node node : libraryNavigation.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                if (button == tagsNavButton) {
                    if (selectedTag != null || tagsExpanded) {
                        button.getStyleClass().add("active");
                    }
                } else if (button != allItemsNavButton
                        && activeFilter.equals(button.getUserData())) {
                    button.getStyleClass().add("active");
                }
            }
        }
        for (javafx.scene.Node node : tagNavigation.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                if (activeFilter.equals(button.getUserData())) {
                    button.getStyleClass().add("active");
                }
            }
        }
    }

    private void setConversationMode(boolean value) {
        conversationMode = value;
        itemsTab.setSelected(!value);
        conversationsTab.setSelected(value);
        offset = 0;
        selectedKnowledge = null;
        selectedHit = null;
        tableStack.getChildren().setAll(value ? conversationTable : knowledgeTable);
        sortChoice.setDisable(value);
        narrowFilterChoice.setDisable(value);
        bulkChoice.setDisable(value);
        formCard.setVisible(!value);
        formCard.setManaged(!value);
        newItemButton.setVisible(!value);
        newItemButton.setManaged(!value);
        refresh();
    }

    private void refresh() {
        if (requestRunning) {
            pendingRefresh = true;
            return;
        }
        requestRunning = true;
        clearStatus();
        String term = queryField.getText() == null ? "" : queryField.getText().trim();
        try {
            background.execute(new RefreshTask(term, conversationMode, favoritesOnly,
                archivedOnly, selectedTag, sortKey(), oldestFirst, offset, selectedCollection));
        } catch (RejectedExecutionException error) {
            requestRunning = false;
            showError("Library is busy. Try again in a moment.");
        }
    }

    private final class RefreshTask implements Runnable {
        private final String term;
        private final boolean conversations;
        private final boolean favoriteOnly;
        private final boolean archiveOnly;
        private final String tag;
        private final String sort;
        private final boolean ascending;
        private final int resultOffset;
        private final UUID resultCollection;

        private RefreshTask(String term, boolean conversations, boolean favoriteOnly,
                boolean archiveOnly, String tag, String sort, boolean ascending,
                int resultOffset, UUID resultCollection) {
            this.term = term;
            this.conversations = conversations;
            this.favoriteOnly = favoriteOnly;
            this.archiveOnly = archiveOnly;
            this.tag = tag;
            this.sort = sort;
            this.ascending = ascending;
            this.resultOffset = resultOffset;
            this.resultCollection = resultCollection;
        }

        public void run() {
            try {
                if (conversations) {
                    loadConversations();
                } else {
                    loadKnowledge();
                }
            } catch (final RuntimeException error) {
                Platform.runLater(new Runnable() {
                    public void run() {
                        failRequest(error);
                    }
                });
            }
        }

        private void loadConversations() {
            List<SearchHit> hits = new ArrayList<SearchHit>();
            if (term.length() > 0) {
                SearchQuery search = new SearchQuery();
                search.setText(term);
                search.setLimit(PAGE_SIZE + 1);
                search.setOffset(resultOffset);
                hits = state.getSearch().search(search);
            }
            final List<SearchHit> loaded = hits;
            Platform.runLater(new Runnable() {
                public void run() {
                    applyConversationPage(loaded, term);
                }
            });
        }

        private void loadKnowledge() {
            final List<KnowledgeItem> items;
            final int count;
            if (resultCollection != null) {
                items = collections.items(resultCollection, term, tag, PAGE_SIZE, resultOffset);
                count = collections.countItems(resultCollection, term, tag);
            } else {
                items = state.getKnowledge().list(term, favoriteOnly, archiveOnly, tag, sort,
                    ascending, PAGE_SIZE, resultOffset);
                count = state.getKnowledge().count(term, favoriteOnly, archiveOnly, tag);
            }
            final int itemCount = state.getKnowledge().count(false, false, null);
            final int favoriteCount = state.getKnowledge().count(true, false, null);
            final int archivedCount = state.getKnowledge().count(false, true, null);
            final List<String> tags = state.getKnowledge().tags();
            final List<KnowledgeCollection> collectionList =
                collections.list(KnowledgeCollectionRepository.MAX_PAGE_SIZE, 0);
            final List<Integer> collectionCounts = new ArrayList<Integer>();
            for (int index = 0; index < collectionList.size(); index++) {
                collectionCounts.add(Integer.valueOf(collections.countItems(
                    collectionList.get(index).getId())));
            }
            Platform.runLater(new Runnable() {
                public void run() {
                    applyKnowledgePage(items, count, itemCount, favoriteCount, archivedCount,
                        tags, collectionList, collectionCounts);
                }
            });
        }
    }

    private void applyKnowledgePage(List<KnowledgeItem> items, int count, int itemCount,
                                    int favoriteCount, int archivedCount, List<String> tags,
                                    List<KnowledgeCollection> collectionList,
                                    List<Integer> collectionCounts) {
        requestRunning = false;
        UUID previousSelection = selectedKnowledge == null ? null : selectedKnowledge.getId();
        currentResultCount = count;
        knowledgeRows.setAll(items);
        conversationRows.clear();
        totalValue.setText(Integer.toString(itemCount));
        favoriteValue.setText(Integer.toString(favoriteCount));
        tagValue.setText(Integer.toString(tags.size()));
        allItemsNavButton.setText("All items   " + itemCount);
        favoritesNavButton.setText("Favorites   " + favoriteCount);
        archivedNavButton.setText("Archived   " + archivedCount);
        rebuildTagNavigation(tags);
        rebuildCollectionNavigation(collectionList, collectionCounts);
        updatePagination(count, items.size());
        clearStatus();
        if (previousSelection != null) {
            KnowledgeItem reloaded = findRow(previousSelection);
            if (reloaded != null) {
                selectedKnowledge = reloaded;
                knowledgeTable.getSelectionModel().select(reloaded);
            } else {
                selectedKnowledge = null;
            }
        }
        runPendingRefresh();
    }

    private void applyConversationPage(List<SearchHit> hits, String term) {
        requestRunning = false;
        UUID previousSelection = selectedHit == null ? null : selectedHit.getMessageId();
        boolean hasMore = hits.size() > PAGE_SIZE;
        ArrayList<SearchHit> visibleHits = new ArrayList<SearchHit>();
        int count = Math.min(PAGE_SIZE, hits.size());
        for (int index = 0; index < count; index++) {
            visibleHits.add(hits.get(index));
        }
        conversationRows.setAll(visibleHits);
        knowledgeRows.clear();
        currentResultCount = visibleHits.size();
        pageStatus.setText(visibleHits.isEmpty() ? "No matching messages"
            : "Page " + (offset / PAGE_SIZE + 1) + " · " + visibleHits.size() + " messages");
        previousButton.setDisable(offset <= 0);
        nextButton.setDisable(!hasMore);
        clearStatus();
        if (previousSelection != null) {
            SearchHit reloaded = findHit(previousSelection);
            if (reloaded != null) {
                selectedHit = reloaded;
                conversationTable.getSelectionModel().select(reloaded);
            } else {
                selectedHit = null;
            }
        }
        runPendingRefresh();
    }

    private void failRequest(RuntimeException error) {
        requestRunning = false;
        showError("Could not load the library: " + error.getMessage());
        runPendingRefresh();
    }

    private void runPendingRefresh() {
        if (pendingRefresh) {
            pendingRefresh = false;
            refresh();
        }
    }

    private void rebuildTagNavigation(List<String> tags) {
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        ArrayList<MenuItem> filters = new ArrayList<MenuItem>();
        filters.add(filterItem("All items", "All items", false, false, null));
        filters.add(filterItem("Favorites", "Favorites", true, false, null));
        filters.add(filterItem("Archived", "Archived", false, true, null));
        for (int index = 0; index < tags.size(); index++) {
            final String tag = tags.get(index);
            filters.add(filterItem(tag, tag, false, false, tag));
            Button button = sidebarButton(tag, "tag", new Runnable() {
                public void run() {
                    applyFilter(tag, false, false, tag);
                }
            });
            if (tag.equals(activeFilter)) {
                button.getStyleClass().add("active");
            }
            nodes.add(button);
        }
        narrowFilterChoice.getItems().setAll(filters);
        narrowFilterChoice.setText("All items".equals(activeFilter) ? "Filter" : activeFilter);
        tagNavigation.getChildren().setAll(nodes);
        updateSidebarSelection();
    }

    private void rebuildCollectionNavigation(List<KnowledgeCollection> list,
                                             List<Integer> counts) {
        this.currentCollections = new ArrayList<KnowledgeCollection>(list);
        ArrayList<javafx.scene.Node> nodes = new ArrayList<javafx.scene.Node>();
        nodes.add(sidebarButton("New collection", "plus", new Runnable() {
            public void run() {
                createCollection();
            }
        }));
        for (int index = 0; index < list.size(); index++) {
            final KnowledgeCollection collection = list.get(index);
            int count = index < counts.size() ? counts.get(index).intValue() : 0;
            Button button = sidebarButton(collection.getName() + "   " + count, "folder",
                new Runnable() {
                    public void run() {
                        applyCollectionFilter(collection);
                    }
                });
            button.setContextMenu(collectionMenu(collection));
            if (collection.getId().equals(selectedCollection)) {
                button.getStyleClass().add("active");
            }
            nodes.add(button);
        }
        collectionNavigation.getChildren().setAll(nodes);
    }

    private ContextMenu collectionMenu(final KnowledgeCollection collection) {
        MenuItem rename = new MenuItem("Rename collection");
        rename.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                renameCollection(collection);
            }
        });
        MenuItem delete = new MenuItem("Delete collection");
        delete.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                deleteCollection(collection);
            }
        });
        return new ContextMenu(rename, delete);
    }

    private void createCollection() {
        String name = promptCollectionName("New collection", "Name the collection", "");
        if (name == null) {
            return;
        }
        final String value = name;
        submit("Creating collection...", new Work() {
            public void run() {
                collections.create(value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                    }
                });
            }
        });
    }

    private void renameCollection(final KnowledgeCollection collection) {
        String name = promptCollectionName("Rename collection", "New name",
            collection.getName());
        if (name == null) {
            return;
        }
        final String value = name;
        submit("Renaming collection...", new Work() {
            public void run() {
                collections.rename(collection.getId(), value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                    }
                });
            }
        });
    }

    private void deleteCollection(final KnowledgeCollection collection) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete collection");
        confirm.setHeaderText("Delete “" + collection.getName() + "”?");
        confirm.setContentText("The entries stay in the library; only the collection is removed.");
        ThemeManager.install(confirm, state);
        if (!confirm.showAndWait().orElse(ButtonType.CANCEL).equals(ButtonType.OK)) {
            return;
        }
        submit("Deleting collection...", new DeleteCollectionWork(collection));
    }

    private void finishCollectionDelete(KnowledgeCollection collection) {
        if (collection.getId().equals(selectedCollection)) {
            selectedCollection = null;
            applyFilter("All items", false, false, null);
        } else {
            refresh();
        }
    }

    private final class DeleteCollectionWork implements Work {
        private final KnowledgeCollection collection;

        private DeleteCollectionWork(KnowledgeCollection collection) {
            this.collection = collection;
        }

        public void run() {
            collections.delete(collection.getId());
            Platform.runLater(new Runnable() {
                public void run() {
                    finishCollectionDelete(collection);
                }
            });
        }
    }

    private String promptCollectionName(String title, String label, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(label);
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        String value = dialog.showAndWait().orElse("");
        String clean = value == null ? "" : value.trim();
        return clean.length() == 0 ? null : clean;
    }

    private void applyArtworkTheme() {
        boolean light = false;
        Scene scene = root.getScene();
        if (scene != null) {
            for (String stylesheet : scene.getStylesheets()) {
                if (stylesheet != null && stylesheet.endsWith("/light.css")) {
                    light = true;
                    break;
                }
            }
        }
        ColorAdjust tone = new ColorAdjust(0, -1, light ? 0 : 0.78, 0);
        branchImage.setEffect(tone);
        mountainImage.setEffect(new ColorAdjust(0, -1, light ? 0 : 0.78, 0));
        branchImage.setOpacity(light ? 0.7 : 0.56);
        mountainImage.setOpacity(light ? 0.68 : 0.58);
    }

    private void updatePagination(int count, int pageItems) {
        int first = count == 0 ? 0 : offset + 1;
        int last = Math.min(offset + pageItems, count);
        pageStatus.setText(count == 0 ? "No entries" : first + "–" + last + " of " + count);
        previousButton.setDisable(offset <= 0);
        nextButton.setDisable(offset + PAGE_SIZE >= count);
    }

    private void changePage(int direction) {
        offset = Math.max(0, offset + direction * PAGE_SIZE);
        refresh();
    }

    private String sortKey() {
        return activeSort;
    }

    private void saveForm() {
        String title = titleField.getText() == null ? "" : titleField.getText().trim();
        String text = contentField.getText() == null ? "" : contentField.getText().trim();
        if (title.length() == 0 && text.length() == 0) {
            showError("Add a title or some content before saving.");
            return;
        }
        final String itemTitle = title;
        final String itemText = text;
        final String source = sourceField.getEditor().getText() == null ? "text"
            : sourceField.getEditor().getText().trim();
        final List<String> tags = parseTags(tagsField.getText());
        final KnowledgeItem editItem = editing ? selectedKnowledge : null;
        submit("Saving knowledge entry...", new Work() {
            public void run() {
                if (editItem == null) {
                    state.getKnowledge().add(itemTitle, source, "", itemText, tags);
                } else {
                    editItem.setTitle(itemTitle);
                    editItem.setSourceType(source.length() == 0 ? "text" : source);
                    editItem.setText(itemText);
                    editItem.setTags(tags);
                    state.getKnowledge().update(editItem);
                }
                Platform.runLater(new Runnable() {
                    public void run() {
                        clearForm();
                        offset = 0;
                        refresh();
                        showSuccess(editItem == null
                            ? "Knowledge entry saved." : "Knowledge entry updated.");
                    }
                });
            }
        });
    }

    private void editSelected() {
        if (selectedKnowledge == null) {
            return;
        }
        editing = true;
        titleField.setText(selectedKnowledge.getTitle());
        sourceField.setValue(selectedKnowledge.getSourceType());
        sourceField.getEditor().setText(selectedKnowledge.getSourceType());
        contentField.setText(selectedKnowledge.getText());
        tagsField.setText(joinTags(selectedKnowledge.getTags()));
        saveButton.setText("Save changes");
        formCard.setTitle("Edit knowledge");
        titleField.requestFocus();
    }

    private void clearForm() {
        editing = false;
        titleField.clear();
        sourceField.setValue(null);
        sourceField.getEditor().clear();
        contentField.clear();
        tagsField.clear();
        saveButton.setText("Save");
        formCard.setTitle("Add knowledge");
        titleField.requestFocus();
    }

    private void toggleFavorite() {
        if (selectedKnowledge == null) {
            return;
        }
        UUID id = selectedKnowledge.getId();
        boolean next = !selectedKnowledge.isFavorite();
        submit("Updating favorite...", new Work() {
            public void run() {
                state.getKnowledge().setFavorite(id, next);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                    }
                });
            }
        });
    }

    private void toggleArchive() {
        if (selectedKnowledge == null) {
            return;
        }
        UUID id = selectedKnowledge.getId();
        boolean next = !selectedKnowledge.isArchived();
        submit(next ? "Archiving entry..." : "Restoring entry...", new Work() {
            public void run() {
                state.getKnowledge().setArchived(id, next);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                    }
                });
            }
        });
    }

    private void deleteSelected() {
        if (selectedKnowledge == null) {
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete knowledge entry");
        confirm.setHeaderText("Delete “" + selectedKnowledge.getTitle() + "”? ");
        confirm.setContentText("This removes the entry and its search index.");
        ThemeManager.install(confirm, state);
        if (confirm.showAndWait().orElse(javafx.scene.control.ButtonType.CANCEL)
                != javafx.scene.control.ButtonType.OK) {
            return;
        }
        UUID id = selectedKnowledge.getId();
        submit("Deleting entry...", new Work() {
            public void run() {
                state.getKnowledge().delete(id);
                Platform.runLater(new Runnable() {
                    public void run() {
                        selectedKnowledge = null;
                        clearForm();
                        refresh();
                    }
                });
            }
        });
    }

    private void saveConversationHit() {
        if (selectedHit == null) {
            return;
        }
        final SearchHit hit = selectedHit;
        submit("Saving conversation message...", new Work() {
            public void run() {
                List<ChatMessage> messages = state.getConversations().messages(
                    hit.getConversationId(), 5000, Long.MAX_VALUE);
                ChatMessage found = null;
                for (int index = 0; index < messages.size(); index++) {
                    if (hit.getMessageId().equals(messages.get(index).getId())) {
                        found = messages.get(index);
                        break;
                    }
                }
                if (found == null) {
                    throw new IllegalStateException(
                        "The original message is no longer available.");
                }
                final String body = found.getText();
                final String title = makeTitle(body, found.getRole());
                state.getKnowledge().add(title, "conversation", found.getId().toString(), body,
                    new ArrayList<String>());
                Platform.runLater(new Runnable() {
                    public void run() {
                        applyFilter("All items", false, false, null);
                        showSuccess("Message saved to the library.");
                    }
                });
            }
        });
    }

    private void showKnowledge(KnowledgeItem item) {
        if (item == null) {
            return;
        }
        selectedKnowledge = item;
        selectedHit = null;
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.setTitle(item.getTitle().length() == 0 ? "Knowledge entry" : item.getTitle());
        dialog.setHeaderText(item.getTitle());
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Label metadata = Ui.muted(item.getSourceType() + " · " + item.getSourceId()
            + " · Updated " + formatDate(item.getUpdatedAt()) + " · " + joinTags(item.getTags()));
        metadata.setWrapText(true);
        TextArea body = new TextArea();
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(16);
        Label pageLabel = Ui.muted("");
        Button previousPage = new Button("Previous");
        Button nextPage = new Button("Next");
        HBox paging = new HBox(8, pageLabel, Ui.spacer(), previousPage, nextPage);
        paging.setAlignment(Pos.CENTER_LEFT);
        VBox related = new VBox(6);
        related.getChildren().add(Ui.muted("Related conversation messages"));
        VBox content = new VBox(10, metadata, body, paging, related);
        content.setPrefWidth(680);
        dialog.getDialogPane().setContent(content);
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        PreviewPager pager = new PreviewPager(item.getId(), body, pageLabel,
            previousPage, nextPage);
        previousPage.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                loadPreviewPage(pager, Math.max(0, pager.offset - pager.pageSize));
            }
        });
        nextPage.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                loadPreviewPage(pager, pager.offset + pager.pageSize);
            }
        });
        loadPreviewPage(pager, 0);
        loadRelatedHits(item, related);
        dialog.showAndWait();
    }

    private void loadPreviewPage(final PreviewPager pager, final int offset) {
        submit("Loading preview...", new Work() {
            public void run() {
                final KnowledgePage page = state.getKnowledge().page(pager.itemId, offset,
                    KNOWLEDGE_PAGE_SIZE);
                Platform.runLater(new Runnable() {
                    public void run() {
                        pager.area.setText(page.getText());
                        pager.label.setText("Page " + page.getPageNumber() + " of "
                            + page.getPageCount() + " · " + page.getTotalLength() + " chars");
                        pager.offset = page.getOffset();
                        pager.pageSize = page.getPageSize();
                        pager.previous.setDisable(!page.hasPrevious());
                        pager.next.setDisable(!page.hasNext());
                    }
                });
            }
        });
    }

    private void loadRelatedHits(final KnowledgeItem item, final VBox box) {
        final String query = item.getTitle().trim();
        if (query.length() == 0) {
            return;
        }
        submit("Finding related messages...", new RelatedHitsWork(query, box));
    }

    private void showRelatedHits(VBox box, List<SearchHit> hits) {
        if (hits.isEmpty()) {
            box.getChildren().add(Ui.muted("No related messages found."));
            return;
        }
        for (int index = 0; index < hits.size(); index++) {
            SearchHit hit = hits.get(index);
            Label row = new Label("· " + hit.getSnippet());
            row.setWrapText(true);
            row.getStyleClass().add("library-tag");
            box.getChildren().add(row);
        }
    }

    private final class RelatedHitsWork implements Work {
        private final String query;
        private final VBox box;

        private RelatedHitsWork(String query, VBox box) {
            this.query = query;
            this.box = box;
        }

        public void run() {
            SearchQuery search = new SearchQuery();
            search.setText(query);
            search.setLimit(5);
            final List<SearchHit> hits = state.getSearch().search(search);
            Platform.runLater(new Runnable() {
                public void run() {
                    showRelatedHits(box, hits);
                }
            });
        }
    }

    private final class PreviewPager {
        private final UUID itemId;
        private final TextArea area;
        private final Label label;
        private final Button previous;
        private final Button next;
        private int offset;
        private int pageSize;

        private PreviewPager(UUID itemId, TextArea area, Label label, Button previous,
                             Button next) {
            this.itemId = itemId;
            this.area = area;
            this.label = label;
            this.previous = previous;
            this.next = next;
            this.offset = 0;
            this.pageSize = KNOWLEDGE_PAGE_SIZE;
        }
    }

    private void showConversation(final SearchHit hit) {
        if (hit == null) {
            return;
        }
        selectedHit = hit;
        selectedKnowledge = null;
        // The search hit carries only a snippet, so the full message is loaded by id.
        submit("Loading conversation message...", new Work() {
            public void run() {
                List<ChatMessage> messages = state.getConversations().messages(
                    hit.getConversationId(), 5000, Long.MAX_VALUE);
                ChatMessage found = null;
                for (int index = 0; index < messages.size(); index++) {
                    if (hit.getMessageId().equals(messages.get(index).getId())) {
                        found = messages.get(index);
                        break;
                    }
                }
                final String body = found == null ? hit.getSnippet() : found.getText();
                final boolean complete = found != null;
                Platform.runLater(new Runnable() {
                    public void run() {
                        showConversationDialog(hit, body, complete);
                    }
                });
            }
        });
    }

    private void showConversationDialog(SearchHit hit, String body, boolean complete) {
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle("Conversation message");
        dialog.setHeaderText("Conversation · " + hit.getRole()
            + (complete ? "" : " · snippet only"));
        TextArea area = new TextArea(body);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(12);
        if (!complete) {
            area.setText(body + "\n\nThe full message is no longer available; "
                + "this is the search snippet.");
        }
        dialog.getDialogPane().setContent(area);
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        dialog.showAndWait();
    }

    private class OpenKnowledgeOnEnter implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER) {
                KnowledgeItem item = knowledgeTable.getSelectionModel().getSelectedItem();
                if (item != null) {
                    showKnowledge(item);
                    event.consume();
                }
            }
        }
    }

    private class OpenHitOnEnter implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER) {
                SearchHit hit = conversationTable.getSelectionModel().getSelectedItem();
                if (hit != null) {
                    showConversation(hit);
                    event.consume();
                }
            }
        }
    }

    private ContextMenu knowledgeMenu(final TableRow<KnowledgeItem> row) {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Open entry");
        open.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                showKnowledge(row.getItem());
            }
        });
        MenuItem edit = new MenuItem("Edit entry");
        edit.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                knowledgeTable.getSelectionModel().select(row.getItem());
                editSelected();
            }
        });
        MenuItem favorite = new MenuItem("Toggle favorite");
        favorite.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                knowledgeTable.getSelectionModel().select(row.getItem());
                toggleFavorite();
            }
        });
        MenuItem archive = new MenuItem("Archive or restore");
        archive.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                knowledgeTable.getSelectionModel().select(row.getItem());
                toggleArchive();
            }
        });
        MenuItem delete = new MenuItem("Delete");
        delete.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                knowledgeTable.getSelectionModel().select(row.getItem());
                deleteSelected();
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

    private ContextMenu conversationMenu(final TableRow<SearchHit> row) {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Open message");
        open.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                showConversation(row.getItem());
            }
        });
        MenuItem save = new MenuItem("Save to library");
        save.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                conversationTable.getSelectionModel().select(row.getItem());
                saveConversationHit();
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

    private void importFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import knowledge files");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("Documents",
                "*.txt", "*.md", "*.markdown", "*.pdf", "*.json", "*.csv"),
            new FileChooser.ExtensionFilter("All files", "*.*"));
        List<java.io.File> files = chooser.showOpenMultipleDialog(ownerWindow());
        if (files == null || files.isEmpty()) {
            return;
        }
        final List<Path> paths = new ArrayList<Path>();
        for (int index = 0; index < files.size(); index++) {
            paths.add(files.get(index).toPath());
        }
        submit("Importing " + paths.size() + " file(s)...", new Work() {
            public void run() throws Exception {
                List<KnowledgeItem> importedItems = importer.importFiles(paths);
                state.getKnowledge().addAll(importedItems);
                final int count = importedItems.size();
                Platform.runLater(new Runnable() {
                    public void run() {
                        applyFilter("All items", false, false, null);
                        showSuccess("Imported " + count + " knowledge item(s).");
                    }
                });
            }
        });
    }

    private void exportLibrary() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(selectedCollection == null
            ? "Export knowledge library" : "Export collection");
        chooser.setInitialFileName(selectedCollection == null
            ? "tetherolide-library.json" : "tetherolide-collection.json");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("JSON", "*.json"),
            new FileChooser.ExtensionFilter("Markdown", "*.md"));
        java.io.File file = chooser.showSaveDialog(ownerWindow());
        if (file == null) {
            return;
        }
        final Path target = file.toPath();
        final boolean markdown = file.getName().toLowerCase(Locale.ROOT).endsWith(".md");
        final UUID collection = selectedCollection;
        submit("Preparing library export...", new Work() {
            public void run() throws Exception {
                final int count = exportTo(target, markdown, collection);
                Platform.runLater(new Runnable() {
                    public void run() {
                        showSuccess("Exported " + count + " entries to "
                            + target.getFileName() + ".");
                    }
                });
            }
        });
    }

    /** Streams items into a temporary file, then moves it over the target. */
    private int exportTo(Path target, boolean markdown, UUID collection) throws IOException {
        Path destination = target.toAbsolutePath();
        Path parent = destination.getParent();
        Path temporary = Files.createTempFile(parent, "tetherolide-export-", ".tmp");
        int count = 0;
        try {
            BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
            try {
                KnowledgeExporter exporter = markdown
                    ? KnowledgeExporter.markdown(writer) : KnowledgeExporter.json(writer);
                if (collection == null) {
                    state.getKnowledge().exportAll(200, exporter.sink());
                } else {
                    collections.exportCollection(collection, 200, exporter.sink());
                }
                count = exporter.finish();
            } finally {
                writer.close();
            }
        } catch (IOException error) {
            Files.deleteIfExists(temporary);
            throw error;
        }
        moveAtomically(temporary, destination);
        return count;
    }

    private void moveAtomically(Path temporary, Path destination) throws IOException {
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } catch (FileAlreadyExistsException targetExists) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private List<KnowledgeItem> selectedItems() {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        items.addAll(knowledgeTable.getSelectionModel().getSelectedItems());
        return items;
    }

    private List<UUID> selectedIds(List<KnowledgeItem> selected) {
        ArrayList<UUID> ids = new ArrayList<UUID>();
        for (int index = 0; index < selected.size(); index++) {
            ids.add(selected.get(index).getId());
        }
        return ids;
    }

    private boolean confirm(String title, String header, String text) {
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(text);
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        return dialog.showAndWait().orElse(ButtonType.CANCEL).equals(ButtonType.OK);
    }

    private void bulkDelete() {
        List<KnowledgeItem> selected = selectedItems();
        if (selected.isEmpty()) {
            showError("Select one or more entries first.");
            return;
        }
        if (!confirm("Delete entries", "Delete " + selected.size() + " selected entries?",
                "This removes the entries and their search index.")) {
            return;
        }
        final List<UUID> ids = selectedIds(selected);
        submit("Deleting entries...", new Work() {
            public void run() {
                final int changed = state.getKnowledge().deleteAll(ids);
                collections.invalidate();
                Platform.runLater(new Runnable() {
                    public void run() {
                        selectedKnowledge = null;
                        clearForm();
                        refresh();
                        showSuccess("Deleted " + changed + " of " + ids.size()
                            + " selected entries.");
                    }
                });
            }
        });
    }

    private void bulkArchive(final boolean archived) {
        List<KnowledgeItem> selected = selectedItems();
        if (selected.isEmpty()) {
            showError("Select one or more entries first.");
            return;
        }
        String verb = archived ? "Archive" : "Restore";
        if (!confirm(verb + " entries", verb + " " + selected.size() + " selected entries?",
                archived ? "Archived entries leave the main library view."
                    : "Restored entries return to the main library view.")) {
            return;
        }
        final List<UUID> ids = selectedIds(selected);
        submit(verb + " entries...", new Work() {
            public void run() {
                final int changed = state.getKnowledge().archiveAll(ids, archived);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                        showSuccess(changed + " of " + ids.size() + " selected entries "
                            + (archived ? "archived." : "restored."));
                    }
                });
            }
        });
    }

    private void bulkTag() {
        List<KnowledgeItem> selected = selectedItems();
        if (selected.isEmpty()) {
            showError("Select one or more entries first.");
            return;
        }
        TextInputDialog dialog = new TextInputDialog("");
        dialog.setTitle("Add tag");
        dialog.setHeaderText(null);
        dialog.setContentText("Tag for " + selected.size() + " selected entries");
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        String tag = dialog.showAndWait().orElse("").trim();
        if (tag.length() == 0) {
            return;
        }
        final String value = tag;
        final List<UUID> ids = selectedIds(selected);
        submit("Tagging entries...", new Work() {
            public void run() {
                final int changed = state.getKnowledge().addTagAll(ids, value);
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                        showSuccess("Tagged " + changed + " of " + ids.size()
                            + " selected entries with “" + value + "”.");
                    }
                });
            }
        });
    }

    private void bulkAddToCollection() {
        List<KnowledgeItem> selected = selectedItems();
        if (selected.isEmpty()) {
            showError("Select one or more entries first.");
            return;
        }
        if (currentCollections.isEmpty()) {
            showError("Create a collection first.");
            return;
        }
        ArrayList<String> names = new ArrayList<String>();
        for (int index = 0; index < currentCollections.size(); index++) {
            names.add(currentCollections.get(index).getName());
        }
        ChoiceDialog<String> dialog = new ChoiceDialog<String>(names.get(0), names);
        dialog.setTitle("Add to collection");
        dialog.setHeaderText(null);
        dialog.setContentText("Collection");
        dialog.initOwner(ownerWindow());
        ThemeManager.install(dialog, state);
        String chosen = dialog.showAndWait().orElse("");
        KnowledgeCollection target = null;
        for (int index = 0; index < currentCollections.size(); index++) {
            if (currentCollections.get(index).getName().equals(chosen)) {
                target = currentCollections.get(index);
                break;
            }
        }
        if (target == null) {
            return;
        }
        final KnowledgeCollection collection = target;
        final List<UUID> ids = selectedIds(selected);
        submit("Adding to collection...", new Work() {
            public void run() {
                int added = 0;
                for (int index = 0; index < ids.size(); index++) {
                    if (collections.addItem(collection.getId(), ids.get(index))) {
                        added++;
                    }
                }
                final int count = added;
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                        showSuccess("Added " + count + " of " + ids.size()
                            + " entries to “" + collection.getName() + "”.");
                    }
                });
            }
        });
    }

    private void bulkRemoveFromCollection() {
        if (selectedCollection == null) {
            showError("Open a collection first.");
            return;
        }
        List<KnowledgeItem> selected = selectedItems();
        if (selected.isEmpty()) {
            showError("Select one or more entries first.");
            return;
        }
        final UUID collectionId = selectedCollection;
        final List<UUID> ids = selectedIds(selected);
        submit("Removing from collection...", new Work() {
            public void run() {
                int removed = 0;
                for (int index = 0; index < ids.size(); index++) {
                    if (collections.removeItem(collectionId, ids.get(index))) {
                        removed++;
                    }
                }
                final int count = removed;
                Platform.runLater(new Runnable() {
                    public void run() {
                        refresh();
                        showSuccess("Removed " + count + " of " + ids.size()
                            + " entries from the collection.");
                    }
                });
            }
        });
    }

    private void submit(String activity, Work work) {
        try {
            background.execute(new SubmitTask(activity, work));
        } catch (RejectedExecutionException error) {
            showError("Library is busy. Try again in a moment.");
        }
    }

    private void showErrorLater(final String activity, final Exception error) {
        Platform.runLater(new Runnable() {
            public void run() {
                showError(activity + " " + error.getMessage());
            }
        });
    }

    private final class SubmitTask implements Runnable {
        private final String activity;
        private final Work work;

        private SubmitTask(String activity, Work work) {
            this.activity = activity;
            this.work = work;
        }

        public void run() {
            try {
                work.run();
            } catch (final Exception error) {
                showErrorLater(activity, error);
            }
        }
    }

    private void clearStatus() {
        Ui.setStatus(status, "");
        status.setVisible(false);
        status.setManaged(false);
    }

    private void showError(String message) {
        Ui.setStatusError(status, message);
        status.setVisible(true);
        status.setManaged(true);
    }

    private void showSuccess(String message) {
        Ui.setStatusSuccess(status, message);
        status.setVisible(true);
        status.setManaged(true);
    }

    private Window ownerWindow() {
        return root.getScene() == null ? null : root.getScene().getWindow();
    }

    private KnowledgeItem findRow(UUID id) {
        for (int index = 0; index < knowledgeRows.size(); index++) {
            if (id.equals(knowledgeRows.get(index).getId())) {
                return knowledgeRows.get(index);
            }
        }
        return null;
    }

    private SearchHit findHit(UUID id) {
        for (int index = 0; index < conversationRows.size(); index++) {
            if (id.equals(conversationRows.get(index).getMessageId())) {
                return conversationRows.get(index);
            }
        }
        return null;
    }

    private List<String> parseTags(String raw) {
        ArrayList<String> tags = new ArrayList<String>();
        if (raw != null) {
            String[] pieces = raw.split(",");
            for (int index = 0; index < pieces.length; index++) {
                String tag = pieces[index].trim();
                if (tag.length() > 0 && !containsIgnoreCase(tags, tag)) {
                    tags.add(tag);
                }
            }
        }
        return tags;
    }

    private boolean containsIgnoreCase(List<String> values, String target) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    private String joinTags(List<String> tags) {
        return tags == null || tags.isEmpty() ? "—" : String.join(", ", tags);
    }

    private String formatDate(long timestamp) {
        if (timestamp <= 0) {
            return "—";
        }
        DateFormat format = new SimpleDateFormat("MMM d, yyyy", Locale.getDefault());
        return format.format(new Date(timestamp));
    }

    private String makeTitle(String text, String role) {
        if (text == null || text.trim().length() == 0) {
            return role == null || role.length() == 0 ? "Conversation message" : role + " message";
        }
        String firstLine = text.trim().split("\\R", 2)[0].trim();
        return firstLine.length() > 68 ? firstLine.substring(0, 65) + "..." : firstLine;
    }

    private class ResponsiveListener implements ChangeListener<Number> {
        public void changed(javafx.beans.value.ObservableValue<? extends Number> observable,
                            Number oldWidth, Number newWidth) {
            double width = newWidth.doubleValue();
            boolean compact = width < 1180;
            boolean condensed = width < 680;
            rightRail.setVisible(!compact);
            rightRail.setManaged(!compact);
            boolean narrow = width < 760;
            javafx.scene.Node sidebar = root.getLeft();
            if (sidebar != null) {
                sidebar.setVisible(!narrow);
                sidebar.setManaged(!narrow);
            }
            narrowFilterChoice.setVisible(narrow);
            narrowFilterChoice.setManaged(narrow);
            narrowFilterChoice.setPrefWidth(condensed ? 102 : 136);
            narrowFilterChoice.setMinWidth(condensed ? 102 : 136);
            itemsTab.setMinWidth(76);
            conversationsTab.setMinWidth(112);
            newItemButton.setText(condensed ? "" : "Add");
            newItemButton.setMinWidth(condensed ? 42 : 78);
            queryField.setMinWidth(condensed ? 40 : 90);
            queryField.setPromptText(condensed ? "Search"
                : narrow ? "Search library" : "Search by title, tag, or content");
            searchControl.setMinWidth(condensed ? 145 : 195);
            branchImage.setVisible(width >= 1100);
            branchImage.setManaged(width >= 1100);
            root.setPadding(narrow ? new Insets(14) : new Insets(22, 26, 24, 26));
        }
    }

    private class ShortcutSceneListener implements ChangeListener<Scene> {
        public void changed(javafx.beans.value.ObservableValue<? extends Scene> observable,
                            Scene oldScene, Scene newScene) {
            detachShortcut();
            if (oldScene != null) {
                oldScene.getStylesheets().removeListener(themeStylesheetListener);
            }
            if (newScene != null) {
                shortcutScene = newScene;
                newScene.getStylesheets().addListener(themeStylesheetListener);
                previousShortcut = newScene.getAccelerators().get(SEARCH_SHORTCUT);
                previousMetaShortcut = newScene.getAccelerators().get(SEARCH_META_SHORTCUT);
                newScene.getAccelerators().put(SEARCH_SHORTCUT, searchAccelerator);
                newScene.getAccelerators().put(SEARCH_META_SHORTCUT, searchAccelerator);
            }
            applyArtworkTheme();
        }

        private void detachShortcut() {
            if (shortcutScene != null) {
                if (shortcutScene.getAccelerators().get(SEARCH_SHORTCUT) == searchAccelerator) {
                    shortcutScene.getAccelerators().remove(SEARCH_SHORTCUT);
                    if (previousShortcut != null) {
                        shortcutScene.getAccelerators().put(SEARCH_SHORTCUT, previousShortcut);
                    }
                }
                if (shortcutScene.getAccelerators().get(SEARCH_META_SHORTCUT) == searchAccelerator) {
                    shortcutScene.getAccelerators().remove(SEARCH_META_SHORTCUT);
                    if (previousMetaShortcut != null) {
                        shortcutScene.getAccelerators().put(SEARCH_META_SHORTCUT,
                            previousMetaShortcut);
                    }
                }
                shortcutScene = null;
                previousShortcut = null;
                previousMetaShortcut = null;
            }
        }
    }

    private interface Work {
        void run() throws Exception;
    }
}
