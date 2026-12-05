package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.provider.Json;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCombination;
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
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Knowledge workspace for saved material and indexed conversation messages. */
public final class LibraryView {

    private static final int PAGE_SIZE = 25;
    private static final KeyCombination SEARCH_SHORTCUT =
        KeyCombination.keyCombination("CTRL+K");
    private static final KeyCombination SEARCH_META_SHORTCUT =
        KeyCombination.keyCombination("META+K");

    private final AppState state;
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("library"), new ThreadPoolExecutor.AbortPolicy());
    private final BorderPane root = new BorderPane();
    private final VBox libraryNavigation = new VBox(4);
    private final VBox tagNavigation = new VBox(3);
    private Button allItemsNavButton;
    private Button favoritesNavButton;
    private Button archivedNavButton;
    private final VBox mainWorkspace = new VBox(14);
    private final VBox rightRail = new VBox(12);
    private final HBox columns = new HBox(16);
    private SectionCard formCard;
    private Label entriesTitle;
    private Button newItemButton;
    private final TextField queryField = new TextField();
    private final TextField titleField = new TextField();
    private final TextField sourceField = new TextField();
    private final TextField tagsField = new TextField();
    private final TextArea contentField = new TextArea();
    private final Label status = Ui.status("");
    private final Label pageStatus = Ui.muted("");
    private final Label totalValue = new Label("—");
    private final Label favoriteValue = new Label("—");
    private final Label tagValue = new Label("—");
    private final Label detailTitle = new Label("Select an entry");
    private final Label detailMeta = Ui.muted("Its full content will appear here.");
    private final TextArea detailText = new TextArea();
    private final Button saveButton = libraryButton("Save item", "primary-button", "save");
    private final Button searchButton = libraryButton("Search", "subtle-button", "refresh");
    private final Button clearButton = libraryButton("Clear", "ghost-button", "clear");
    private final Button previousButton = libraryButton("Previous", "subtle-button", "previous");
    private final Button nextButton = libraryButton("Next", "subtle-button", "next");
    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton itemsTab = new ToggleButton("All items");
    private final ToggleButton conversationsTab = new ToggleButton("Conversations");
    private final MenuButton sortChoice = new MenuButton("Recently updated");
    private final MenuButton filterChoice = new MenuButton("All items");
    private final ToggleButton oldestFirst = new ToggleButton("Oldest first");
    private final TableView<KnowledgeItem> knowledgeTable = new TableView<KnowledgeItem>();
    private final TableView<SearchHit> conversationTable = new TableView<SearchHit>();
    private final ObservableList<KnowledgeItem> knowledgeRows =
        FXCollections.observableArrayList();
    private final ObservableList<SearchHit> conversationRows =
        FXCollections.observableArrayList();
    private final StackPane tableStack = new StackPane();
    private final Button editButton = libraryButton("Edit entry", "subtle-button", "edit");
    private final Button favoriteButton = libraryButton("Favorite", "ghost-button", "favorite");
    private final Button archiveButton = libraryButton("Archive", "ghost-button", "archive");
    private final Button deleteButton = libraryButton("Delete", "danger-button", "delete");
    private final Button saveConversationButton = libraryButton("Save to library",
        "primary-button", "save-conversation");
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
    private final Runnable searchAccelerator = new Runnable() {
        public void run() {
            queryField.requestFocus();
            queryField.selectAll();
        }
    };

    public LibraryView(AppState stateValue) {
        this.state = stateValue;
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
        }
    }

    private void buildControls() {
        queryField.getStyleClass().add("search-field");
        queryField.setPromptText("Search titles, tags, content, or conversations");
        queryField.setOnAction(action("refresh"));
        titleField.setPromptText("A concise title");
        sourceField.setPromptText("e.g. book, article, notes");
        contentField.setPromptText("Write your knowledge here...");
        contentField.setWrapText(true);
        contentField.setPrefRowCount(4);
        tagsField.setPromptText("Add tags, separated by commas");
        detailText.setEditable(false);
        detailText.setWrapText(true);
        detailText.setPrefRowCount(10);
        detailText.getStyleClass().add("library-detail-text");
        itemsTab.setToggleGroup(modeGroup);
        conversationsTab.setToggleGroup(modeGroup);
        itemsTab.setSelected(true);
        itemsTab.getStyleClass().add("library-tab");
        conversationsTab.getStyleClass().add("library-tab");
        itemsTab.setOnAction(action("items"));
        conversationsTab.setOnAction(action("conversations"));
        sortChoice.getItems().setAll(sortItem("Recently updated", "updated"),
            sortItem("Title A–Z", "title"), sortItem("Source A–Z", "source"),
            sortItem("Created", "created"));
        filterChoice.setText("All items");
        filterChoice.getStyleClass().add("library-filter-choice");
        sortChoice.getStyleClass().add("library-sort-choice");
        filterChoice.setPrefWidth(140);
        sortChoice.setPrefWidth(160);
        oldestFirst.getStyleClass().add("library-sort-direction");
        oldestFirst.setOnAction(action("refresh"));
        FocusSupport.install(searchButton, "Search saved knowledge and conversations");
        FocusSupport.install(saveButton, "Save the knowledge entry");
        FocusSupport.install(clearButton, "Clear the knowledge form");
        FocusSupport.install(previousButton, "Previous page of results");
        FocusSupport.install(nextButton, "Next page of results");
        FocusSupport.install(saveConversationButton, "Save selected conversation message");
    }

    private void buildTables() {
        knowledgeTable.setItems(knowledgeRows);
        knowledgeTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        knowledgeTable.setPlaceholder(new Label("No knowledge entries match this view."));
        knowledgeTable.setRowFactory(new Callback<TableView<KnowledgeItem>,
                TableRow<KnowledgeItem>>() {
            public TableRow<KnowledgeItem> call(TableView<KnowledgeItem> table) {
                final TableRow<KnowledgeItem> row = new TableRow<KnowledgeItem>();
                row.setContextMenu(knowledgeMenu(row));
                row.setOnMouseClicked(new EventHandler<MouseEvent>() {
                    public void handle(MouseEvent event) {
                        if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY
                                && event.getClickCount() == 2) {
                            showKnowledge(row.getItem());
                        }
                    }
                });
                return row;
            }
        });
        knowledgeTable.getSelectionModel().selectedItemProperty().addListener(
            new ChangeListener<KnowledgeItem>() {
                public void changed(ObservableValue<? extends KnowledgeItem> observable,
                                    KnowledgeItem oldItem, KnowledgeItem newItem) {
                    selectedKnowledge = newItem;
                    selectedHit = null;
                    updateDetails();
                }
            });

        TableColumn<KnowledgeItem, String> favoriteColumn = knowledgeColumn("", 0);
        favoriteColumn.setPrefWidth(42);
        favoriteColumn.setMinWidth(42);
        favoriteColumn.setMaxWidth(48);
        favoriteColumn.setSortable(false);
        favoriteColumn.setCellFactory(new Callback<TableColumn<KnowledgeItem, String>,
                TableCell<KnowledgeItem, String>>() {
            public TableCell<KnowledgeItem, String> call(TableColumn<KnowledgeItem, String> column) {
                return new TableCell<KnowledgeItem, String>() {
                    @Override
                    protected void updateItem(String value, boolean empty) {
                        super.updateItem(value, empty);
                        setText(empty ? null : value);
                        getStyleClass().remove("favorite-mark");
                        if (!empty) {
                            getStyleClass().add("favorite-mark");
                        }
                        setAlignment(Pos.CENTER);
                    }
                };
            }
        });
        TableColumn<KnowledgeItem, String> titleColumn = knowledgeColumn("Title", 1);
        titleColumn.setPrefWidth(300);
        titleColumn.setMinWidth(160);
        TableColumn<KnowledgeItem, String> sourceColumn = knowledgeColumn("Source", 2);
        sourceColumn.setPrefWidth(105);
        sourceColumn.setMinWidth(78);
        TableColumn<KnowledgeItem, String> tagsColumn = knowledgeColumn("Tags", 3);
        tagsColumn.setPrefWidth(180);
        tagsColumn.setMinWidth(110);
        TableColumn<KnowledgeItem, String> updatedColumn = knowledgeColumn("Updated", 4);
        updatedColumn.setPrefWidth(125);
        updatedColumn.setMinWidth(100);
        knowledgeTable.getColumns().add(favoriteColumn);
        knowledgeTable.getColumns().add(titleColumn);
        knowledgeTable.getColumns().add(sourceColumn);
        knowledgeTable.getColumns().add(tagsColumn);
        knowledgeTable.getColumns().add(updatedColumn);

        conversationTable.setItems(conversationRows);
        conversationTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        conversationTable.setPlaceholder(new Label("Search a phrase to find conversation messages."));
        conversationTable.setRowFactory(new Callback<TableView<SearchHit>, TableRow<SearchHit>>() {
            public TableRow<SearchHit> call(TableView<SearchHit> table) {
                final TableRow<SearchHit> row = new TableRow<SearchHit>();
                row.setContextMenu(conversationMenu(row));
                row.setOnMouseClicked(new EventHandler<MouseEvent>() {
                    public void handle(MouseEvent event) {
                        if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY
                                && event.getClickCount() == 2) {
                            showConversation(row.getItem());
                        }
                    }
                });
                return row;
            }
        });
        conversationTable.getSelectionModel().selectedItemProperty().addListener(
            new ChangeListener<SearchHit>() {
                public void changed(ObservableValue<? extends SearchHit> observable,
                                    SearchHit oldItem, SearchHit newItem) {
                    selectedHit = newItem;
                    selectedKnowledge = null;
                    updateDetails();
                }
            });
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
        tableStack.getChildren().setAll(knowledgeTable);
        VBox.setVgrow(tableStack, Priority.ALWAYS);
    }

    private MenuItem sortItem(String label, final String sortKey) {
        final String displayedLabel = label;
        MenuItem item = new MenuItem(displayedLabel);
        item.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                activeSort = sortKey;
                activeSortLabel = displayedLabel;
                sortChoice.setText(activeSortLabel);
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
        Label eyebrow = new Label("LIBRARY");
        eyebrow.getStyleClass().add("library-eyebrow");
        Label heading = new Label("Browse");
        heading.getStyleClass().add("library-sidebar-title");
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
        libraryNavigation.getChildren().setAll(allItemsNavButton, favoritesNavButton,
            archivedNavButton);
        allItemsNavButton.getStyleClass().add("active");
        Label tagsHeading = new Label("TAGS");
        tagsHeading.getStyleClass().add("library-eyebrow");
        VBox navBody = new VBox(14, eyebrow, heading, libraryNavigation,
            new Separator(), tagsHeading, tagNavigation);
        navBody.getStyleClass().add("library-sidebar-inner");
        navBody.setPadding(new Insets(8, 12, 12, 0));
        navBody.setMinWidth(168);
        navBody.setPrefWidth(188);
        ScrollPane scroll = new ScrollPane(navBody);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("library-sidebar-scroll");
        scroll.setMinWidth(168);
        scroll.setPrefWidth(188);
        return scroll;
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
        PageHeader header = new PageHeader("Knowledge Library",
            "Capture, organize, and reuse important knowledge across your work.", null);
        HBox tabs = new HBox(6, itemsTab, conversationsTab, filterChoice);
        MenuButton actions = new MenuButton("Actions");
        MenuItem importAction = new MenuItem("Import files");
        importAction.setOnAction(action("import"));
        MenuItem conversationAction = new MenuItem("From conversation");
        conversationAction.setOnAction(action("conversation-action"));
        MenuItem exportAction = new MenuItem("Export library");
        exportAction.setOnAction(action("export"));
        actions.getItems().setAll(importAction, conversationAction, exportAction);
        newItemButton = libraryButton("Add", "primary-button", "add");
        HBox actionButtons = new HBox(8, queryField, searchButton, Ui.spacer(), actions,
            newItemButton);
        HBox.setHgrow(queryField, Priority.ALWAYS);
        actionButtons.setAlignment(Pos.CENTER_LEFT);
        VBox actionRow = new VBox(8, tabs, actionButtons);
        queryField.setPrefWidth(380);

        formCard = new SectionCard("Add knowledge",
            "Store useful material with a source and searchable tags.", buildForm());
        formCard.getStyleClass().add("library-form-card");

        HBox listHeading = new HBox(10);
        entriesTitle = new Label("Knowledge entries");
        entriesTitle.getStyleClass().add("library-section-title");
        oldestFirst.setMinHeight(34);
        listHeading.getChildren().setAll(entriesTitle, Ui.spacer(), sortChoice, oldestFirst);
        listHeading.setAlignment(Pos.CENTER_LEFT);

        HBox paging = new HBox(10, pageStatus, Ui.spacer(), previousButton, nextButton);
        paging.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("library-status");
        VBox results = new VBox(9, listHeading, tableStack, paging, status);
        results.getStyleClass().add("library-results");
        VBox.setVgrow(tableStack, Priority.ALWAYS);

        mainWorkspace.getChildren().setAll(header, actionRow, formCard, results);
        VBox.setVgrow(results, Priority.ALWAYS);
        buildRightRail();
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
        fields.add(fieldLabel("Title"), 0, 0);
        fields.add(titleField, 1, 0);
        fields.add(fieldLabel("Source"), 2, 0);
        fields.add(sourceField, 3, 0);

        GridPane body = new GridPane();
        body.setHgap(14);
        body.setVgap(9);
        ColumnConstraints bodyLabel = new ColumnConstraints();
        bodyLabel.setMinWidth(62);
        ColumnConstraints bodyField = new ColumnConstraints();
        bodyField.setHgrow(Priority.ALWAYS);
        body.getColumnConstraints().setAll(bodyLabel, bodyField);
        contentField.setPrefHeight(112);
        body.add(fieldLabel("Content"), 0, 0);
        body.add(contentField, 1, 0);
        body.add(fieldLabel("Tags"), 0, 1);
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

    private Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("library-field-label");
        return label;
    }

    private void buildRightRail() {
        Button importButton = actionButton("Import files", "folder", action("import"));
        Button fromConversationButton = actionButton("From conversation", "chat",
            action("conversation-action"));
        Button exportButton = actionButton("Export library", "export", action("export"));
        VBox quickActions = new VBox(2, importButton, fromConversationButton, exportButton);
        SectionCard actionsCard = new SectionCard("Quick actions", null, quickActions);
        actionsCard.getStyleClass().add("library-rail-card");

        HBox stats = new HBox(0, statistic("Items", totalValue), statistic("Favorites", favoriteValue),
            statistic("Tags", tagValue));
        stats.getChildren().get(1).getStyleClass().add("separated");
        stats.getChildren().get(2).getStyleClass().add("separated");
        stats.getStyleClass().add("library-statistics");
        SectionCard statsCard = new SectionCard("In your library", null, stats);
        statsCard.getStyleClass().add("library-rail-card");

        detailTitle.getStyleClass().add("library-detail-title");
        detailText.setMinHeight(170);
        VBox details = new VBox(8, detailTitle, detailMeta, detailText,
            new HBox(6, editButton, favoriteButton),
            new HBox(6, archiveButton, deleteButton), saveConversationButton);
        details.getStyleClass().add("library-detail");
        SectionCard detailCard = new SectionCard("Entry details", null, details);
        detailCard.getStyleClass().add("library-rail-card");
        rightRail.getChildren().setAll(actionsCard, statsCard, detailCard);
        rightRail.setPrefWidth(242);
        rightRail.setMinWidth(220);
        rightRail.setMaxWidth(272);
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
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("library-stat");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private void applyFilter(String filter, boolean favoriteOnly, boolean archiveOnly,
                             String tag) {
        conversationMode = false;
        itemsTab.setSelected(true);
        conversationsTab.setSelected(false);
        tableStack.getChildren().setAll(knowledgeTable);
        sortChoice.setDisable(false);
        oldestFirst.setDisable(false);
        filterChoice.setDisable(false);
        formCard.setVisible(true);
        formCard.setManaged(true);
        newItemButton.setVisible(true);
        newItemButton.setManaged(true);
        entriesTitle.setText("Knowledge entries");
        saveConversationButton.setVisible(false);
        saveConversationButton.setManaged(false);
        selectedKnowledge = null;
        selectedHit = null;
        updateDetails();
        favoritesOnly = favoriteOnly;
        archivedOnly = archiveOnly;
        selectedTag = tag;
        activeFilter = filter;
        filterChoice.setText(filter);
        offset = 0;
        updateSidebarSelection();
        refresh();
    }

    private void updateSidebarSelection() {
        for (javafx.scene.Node node : libraryNavigation.getChildren()) {
            if (node instanceof Button) {
                Button button = (Button) node;
                button.getStyleClass().remove("active");
                if (activeFilter.equals(button.getUserData())) {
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
        oldestFirst.setDisable(value);
        filterChoice.setDisable(value);
        filterChoice.setText(activeFilter);
        sortChoice.setText(activeSortLabel);
        formCard.setVisible(!value);
        formCard.setManaged(!value);
        newItemButton.setVisible(!value);
        newItemButton.setManaged(!value);
        entriesTitle.setText(value ? "Conversation search results" : "Knowledge entries");
        saveConversationButton.setVisible(value);
        saveConversationButton.setManaged(value);
        updateDetails();
        refresh();
    }

    private void refresh() {
        if (requestRunning) {
            pendingRefresh = true;
            return;
        }
        requestRunning = true;
        searchButton.setDisable(true);
        final String term = queryField.getText() == null ? "" : queryField.getText().trim();
        final boolean conversations = conversationMode;
        final boolean favoriteOnly = favoritesOnly;
        final boolean archiveOnly = archivedOnly;
        final String tag = selectedTag;
        final String sort = sortKey();
        final boolean ascending = oldestFirst.isSelected();
        final int resultOffset = offset;
        Ui.setStatus(status, conversations ? "Searching indexed conversations..."
            : "Loading library entries...");
        try {
            background.execute(new Runnable() {
                public void run() {
                    try {
                        if (conversations) {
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
                        } else {
                            final List<KnowledgeItem> items = state.getKnowledge().list(term,
                                favoriteOnly, archiveOnly, tag, sort, ascending, PAGE_SIZE,
                                resultOffset);
                            final int count = state.getKnowledge().count(term, favoriteOnly,
                                archiveOnly, tag);
                            final int itemCount = state.getKnowledge().count(false, false, null);
                            final int favoriteCount = state.getKnowledge().count(true, false, null);
                            final int archivedCount = state.getKnowledge().count(false, true, null);
                            final List<String> tags = state.getKnowledge().tags();
                            Platform.runLater(new Runnable() {
                                public void run() {
                                    applyKnowledgePage(items, count, itemCount, favoriteCount,
                                        archivedCount, tags);
                                }
                            });
                        }
                    } catch (final RuntimeException error) {
                        Platform.runLater(new Runnable() {
                            public void run() {
                                failRequest(error);
                            }
                        });
                    }
                }
            });
        } catch (RejectedExecutionException error) {
            requestRunning = false;
            searchButton.setDisable(false);
            Ui.setStatusError(status, "Library is busy. Try again in a moment.");
        }
    }

    private void applyKnowledgePage(List<KnowledgeItem> items, int count, int itemCount,
                                    int favoriteCount, int archivedCount, List<String> tags) {
        requestRunning = false;
        searchButton.setDisable(false);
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
        updatePagination(count, items.size());
        Ui.setStatus(status, "");
        if (previousSelection != null) {
            KnowledgeItem reloaded = findRow(previousSelection);
            if (reloaded != null) {
                selectedKnowledge = reloaded;
                knowledgeTable.getSelectionModel().select(reloaded);
            } else {
                selectedKnowledge = null;
                updateDetails();
            }
        }
        runPendingRefresh();
    }

    private void applyConversationPage(List<SearchHit> hits, String term) {
        requestRunning = false;
        searchButton.setDisable(false);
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
        Ui.setStatus(status, term.length() == 0
            ? "Search conversation messages by phrase, role, or topic."
            : (visibleHits.isEmpty() ? "No conversation messages match this search." : ""));
        if (previousSelection != null) {
            SearchHit reloaded = findHit(previousSelection);
            if (reloaded != null) {
                selectedHit = reloaded;
                conversationTable.getSelectionModel().select(reloaded);
            } else {
                selectedHit = null;
                updateDetails();
            }
        }
        runPendingRefresh();
    }

    private void failRequest(RuntimeException error) {
        requestRunning = false;
        searchButton.setDisable(false);
        Ui.setStatusError(status, "Could not load the library: " + error.getMessage());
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
        filterChoice.getItems().setAll(filters);
        filterChoice.setText(activeFilter);
        tagNavigation.getChildren().setAll(nodes);
        updateSidebarSelection();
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
            Ui.setStatusError(status, "Add a title or some content before saving.");
            return;
        }
        final String itemTitle = title;
        final String itemText = text;
        final String source = sourceField.getText() == null ? "text" : sourceField.getText().trim();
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
                        Ui.setStatusSuccess(status, editItem == null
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
        sourceField.setText(selectedKnowledge.getSourceType());
        contentField.setText(selectedKnowledge.getText());
        tagsField.setText(joinTags(selectedKnowledge.getTags()));
        saveButton.setText("Save changes");
        ((Label) formCard.getChildren().get(0)).setText("Edit knowledge");
        titleField.requestFocus();
    }

    private void clearForm() {
        editing = false;
        titleField.clear();
        sourceField.clear();
        contentField.clear();
        tagsField.clear();
        saveButton.setText("Save item");
        ((Label) formCard.getChildren().get(0)).setText("Add knowledge");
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
                        Ui.setStatusSuccess(status, "Message saved to the library.");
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
        updateDetails();
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle(item.getTitle());
        dialog.setHeaderText(item.getTitle());
        Label metadata = Ui.muted(item.getSourceType() + " · Updated "
            + formatDate(item.getUpdatedAt()) + " · " + joinTags(item.getTags()));
        TextArea body = new TextArea(item.getText());
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(16);
        VBox content = new VBox(10, metadata, body);
        content.setPrefWidth(640);
        dialog.getDialogPane().setContent(content);
        ThemeManager.install(dialog, state);
        dialog.showAndWait();
    }

    private void showConversation(SearchHit hit) {
        if (hit == null) {
            return;
        }
        selectedHit = hit;
        selectedKnowledge = null;
        updateDetails();
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle("Conversation message");
        dialog.setHeaderText("Conversation · " + hit.getRole());
        TextArea body = new TextArea(hit.getSnippet());
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(12);
        dialog.getDialogPane().setContent(body);
        ThemeManager.install(dialog, state);
        dialog.showAndWait();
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

    private void updateDetails() {
        if (selectedKnowledge != null) {
            detailTitle.setText(selectedKnowledge.getTitle());
            detailMeta.setText(selectedKnowledge.getSourceType() + " · Updated "
                + formatDate(selectedKnowledge.getUpdatedAt()) + " · "
                + joinTags(selectedKnowledge.getTags()));
            detailText.setText(selectedKnowledge.getText());
            editButton.setDisable(false);
            favoriteButton.setDisable(false);
            favoriteButton.setText(selectedKnowledge.isFavorite() ? "Unfavorite" : "Favorite");
            archiveButton.setDisable(false);
            archiveButton.setText(selectedKnowledge.isArchived() ? "Restore" : "Archive");
            deleteButton.setDisable(false);
            saveConversationButton.setDisable(true);
        } else if (selectedHit != null) {
            detailTitle.setText("Conversation message");
            detailMeta.setText(selectedHit.getRole() + " · " + formatDate(selectedHit.getCreatedAt()));
            detailText.setText(selectedHit.getSnippet());
            editButton.setDisable(true);
            favoriteButton.setDisable(true);
            archiveButton.setDisable(true);
            deleteButton.setDisable(true);
            saveConversationButton.setDisable(false);
        } else {
            detailTitle.setText("Select an entry");
            detailMeta.setText("Its full content will appear here.");
            detailText.clear();
            editButton.setDisable(true);
            favoriteButton.setDisable(true);
            archiveButton.setDisable(true);
            deleteButton.setDisable(true);
            saveConversationButton.setDisable(true);
        }
    }

    private void importFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import knowledge files");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("Text and JSON", "*.txt", "*.md", "*.markdown", "*.json"),
            new FileChooser.ExtensionFilter("All files", "*.*"));
        List<java.io.File> files = chooser.showOpenMultipleDialog(ownerWindow());
        if (files == null || files.isEmpty()) {
            return;
        }
        final List<java.io.File> selectedFiles = new ArrayList<java.io.File>(files);
        submit("Importing " + selectedFiles.size() + " file(s)...", new Work() {
            public void run() throws Exception {
                ArrayList<KnowledgeItem> importedItems = new ArrayList<KnowledgeItem>();
                for (int index = 0; index < selectedFiles.size(); index++) {
                    importedItems.addAll(parseImportFile(selectedFiles.get(index)));
                }
                state.getKnowledge().addAll(importedItems);
                final int count = importedItems.size();
                Platform.runLater(new Runnable() {
                    public void run() {
                        applyFilter("All items", false, false, null);
                        Ui.setStatusSuccess(status,
                            "Imported " + count + " knowledge item(s).");
                    }
                });
            }
        });
    }

    private List<KnowledgeItem> parseImportFile(java.io.File file) throws IOException {
        String fileName = file.getName();
        String lower = fileName.toLowerCase(Locale.ROOT);
        String source = lower.endsWith(".md") || lower.endsWith(".markdown")
            ? "markdown" : lower.endsWith(".json") ? "import" : "text";
        String body = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        ArrayList<KnowledgeItem> parsed = new ArrayList<KnowledgeItem>();
        if (lower.endsWith(".json")) {
            String itemsJson = Json.field(body, "items");
            if (itemsJson.length() == 0) {
                throw new IOException("JSON file has no items array: " + fileName);
            }
            List<String> items = Json.elements(itemsJson);
            for (int index = 0; index < items.size(); index++) {
                Map<String, String> fields = Json.object(items.get(index));
                KnowledgeItem item = new KnowledgeItem();
                item.setTitle(valueOr(fields.get("title"), fileName));
                item.setSourceType(valueOr(fields.get("sourceType"), "import"));
                item.setSourceId(fields.get("sourceId"));
                item.setText(fields.get("text"));
                item.setTags(parseTagArray(fields.get("tags")));
                item.setFavorite(Json.bool(fields.get("favorite")));
                item.setArchived(Json.bool(fields.get("archived")));
                item.setCreatedAt(Json.number(fields.get("createdAt"), System.currentTimeMillis()));
                parsed.add(item);
            }
            return parsed;
        }
        KnowledgeItem item = new KnowledgeItem();
        item.setTitle(stripExtension(fileName));
        item.setSourceType(source);
        item.setSourceId(file.toPath().toAbsolutePath().toString());
        item.setText(body);
        item.setTags(new ArrayList<String>());
        parsed.add(item);
        return parsed;
    }

    private List<String> parseTagArray(String json) throws IOException {
        ArrayList<String> tags = new ArrayList<String>();
        if (json == null || json.length() == 0) {
            return tags;
        }
        List<String> values = Json.elements(json);
        tags.addAll(values);
        return tags;
    }

    private void exportLibrary() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export knowledge library");
        chooser.setInitialFileName("tetherolide-library.json");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        java.io.File file = chooser.showSaveDialog(ownerWindow());
        if (file == null) {
            return;
        }
        submit("Preparing library export...", new Work() {
            public void run() throws Exception {
                List<KnowledgeItem> all =
                    new ArrayList<KnowledgeItem>(state.getKnowledge().listAll());
                all.addAll(state.getKnowledge().list(false, true, null, "updated", false,
                    Integer.MAX_VALUE, 0));
                String json = exportJson(all);
                writeExportAtomically(file.toPath(), json);
                Platform.runLater(new Runnable() {
                    public void run() {
                        Ui.setStatusSuccess(status,
                            "Exported " + all.size() + " entries to " + file.getName() + ".");
                    }
                });
            }
        });
    }

    private void writeExportAtomically(Path target, String contents) throws IOException {
        Path destination = target.toAbsolutePath();
        Path parent = destination.getParent();
        Path temporary = Files.createTempFile(parent, "tetherolide-export-", ".tmp");
        try {
            Files.write(temporary, contents.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            } catch (FileAlreadyExistsException targetExists) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private String exportJson(List<KnowledgeItem> items) {
        StringBuilder output = new StringBuilder("{\"format\":1,\"items\":[");
        for (int index = 0; index < items.size(); index++) {
            if (index > 0) {
                output.append(',');
            }
            KnowledgeItem item = items.get(index);
            output.append("{\"title\":").append(Json.quote(item.getTitle()));
            output.append(",\"sourceType\":").append(Json.quote(item.getSourceType()));
            output.append(",\"sourceId\":").append(Json.quote(item.getSourceId()));
            output.append(",\"text\":").append(Json.quote(item.getText()));
            output.append(",\"createdAt\":").append(item.getCreatedAt());
            output.append(",\"favorite\":").append(item.isFavorite());
            output.append(",\"archived\":").append(item.isArchived());
            output.append(",\"tags\":[");
            for (int tagIndex = 0; tagIndex < item.getTags().size(); tagIndex++) {
                if (tagIndex > 0) {
                    output.append(',');
                }
                output.append(Json.quote(item.getTags().get(tagIndex)));
            }
            output.append("]}");
        }
        return output.append("]}").toString();
    }

    private void submit(String activity, Work work) {
        Ui.setStatus(status, activity);
        try {
            background.execute(new Runnable() {
                public void run() {
                    try {
                        work.run();
                    } catch (final Exception error) {
                        Platform.runLater(new Runnable() {
                            public void run() {
                                Ui.setStatusError(status, activity + " " + error.getMessage());
                            }
                        });
                    }
                }
            });
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(status, "Library is busy. Try again in a moment.");
        }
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

    private String valueOr(String value, String fallback) {
        return value == null || value.length() == 0 ? fallback : value;
    }

    private String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 ? fileName : fileName.substring(0, dot);
    }

    private class ResponsiveListener implements ChangeListener<Number> {
        public void changed(javafx.beans.value.ObservableValue<? extends Number> observable,
                            Number oldWidth, Number newWidth) {
            boolean compact = newWidth.doubleValue() < 1060;
            rightRail.setVisible(!compact);
            rightRail.setManaged(!compact);
            boolean narrow = newWidth.doubleValue() < 760;
            javafx.scene.Node sidebar = root.getLeft();
            if (sidebar != null) {
                sidebar.setVisible(!narrow);
                sidebar.setManaged(!narrow);
            }
            root.setPadding(narrow ? new Insets(14) : new Insets(22, 26, 24, 26));
        }
    }

    private class ShortcutSceneListener implements ChangeListener<Scene> {
        public void changed(javafx.beans.value.ObservableValue<? extends Scene> observable,
                            Scene oldScene, Scene newScene) {
            detachShortcut();
            if (newScene != null) {
                shortcutScene = newScene;
                previousShortcut = newScene.getAccelerators().get(SEARCH_SHORTCUT);
                previousMetaShortcut = newScene.getAccelerators().get(SEARCH_META_SHORTCUT);
                newScene.getAccelerators().put(SEARCH_SHORTCUT, searchAccelerator);
                newScene.getAccelerators().put(SEARCH_META_SHORTCUT, searchAccelerator);
            }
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
