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
public final class LibraryView implements LibraryBackground.ErrorSink,
        KnowledgeTablePart.Host, ConversationTablePart.Host, LibraryDialogs.Host,
        LibraryTransfer.Host, LibraryBulk.Host, LibrarySidebar.Host,
        LibraryRefreshTask.Host {

    private static final int PAGE_SIZE = 25;


    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final LibraryBackground background = new LibraryBackground();
    private final LibraryDialogs dialogs;
    private final LibraryTransfer transfer;
    private final LibraryBulk bulk;
    private final LibrarySidebar sidebar;
    private final LibraryChrome chrome;
    private final BorderPane root = new BorderPane();
    private MenuButton narrowFilterChoice;
    private MenuButton bulkChoice;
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
    private KnowledgeTablePart knowledgeTable;
    private ConversationTablePart conversationTable;
    private final StackPane tableStack = new StackPane();
    private final ImageView branchImage = new ImageView();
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


    public LibraryView(AppState stateValue) {
        this.state = stateValue;
        this.collections = new KnowledgeCollectionRepository(stateValue.getDatabase());
        this.sidebar = new LibrarySidebar(stateValue, collections, this);
        this.dialogs = new LibraryDialogs(stateValue, background, this, this);
        this.transfer = new LibraryTransfer(stateValue, collections, background, this, this);
        buildControls();
        buildTables();
        this.bulk = new LibraryBulk(stateValue, collections, knowledgeTable, background, this, this);
        buildWorkspace();
        root.getStyleClass().add("library-root");
        root.setCenter(columns);
        columns.getStyleClass().add("library-columns");
        columns.getChildren().add(mainWorkspace);
        columns.getChildren().add(rightRail);
        HBox.setHgrow(mainWorkspace, Priority.ALWAYS);
        HBox.setHgrow(rightRail, Priority.NEVER);
        mainWorkspace.setMinWidth(0);
        root.setPadding(new Insets(22, 26, 24, 26));
        root.setLeft(sidebar.node());
        BorderPane.setMargin(root.getLeft(), new Insets(0, 20, 0, 0));
        this.chrome = new LibraryChrome(root, rightRail, narrowFilterChoice, itemsTab,
            conversationsTab, newItemButton, queryField, searchControl, branchImage,
            sidebar.mountainImage());
        chrome.install();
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
        if (runItemAction(command)) {
            return;
        }
        if (runBulkAction(command)) {
            return;
        }
        runModeAction(command);
    }

    private boolean runItemAction(String command) {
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
        } else {
            return false;
        }
        return true;
    }

    private boolean runBulkAction(String command) {
        if ("import".equals(command)) {
            importFiles();
        } else if ("export".equals(command)) {
            exportLibrary();
        } else if ("bulk-delete".equals(command)) {
            bulk.deleteSelected();
        } else if ("bulk-archive".equals(command)) {
            bulk.archive(true);
        } else if ("bulk-restore".equals(command)) {
            bulk.archive(false);
        } else if ("bulk-tag".equals(command)) {
            bulk.tag();
        } else if ("bulk-collection".equals(command)) {
            bulk.addToCollection();
        } else if ("bulk-remove-collection".equals(command)) {
            bulk.removeFromCollection();
        } else {
            return false;
        }
        return true;
    }

    private void runModeAction(String command) {
        if ("items".equals(command)) {
            setConversationMode(false);
        } else if ("conversations".equals(command)) {
            setConversationMode(true);
        } else if ("add".equals(command)) {
            clearForm();
            titleField.requestFocus();
        } else if ("conversation-action".equals(command)) {
            setConversationMode(true);
            queryField.requestFocus();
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
        narrowFilterChoice = sidebar.narrowFilterChoice();
        FocusSupport.install(queryField, "Search saved knowledge and conversations");
        FocusSupport.install(sortChoice, "Sort knowledge entries");
        FocusSupport.install(narrowFilterChoice, "Filter knowledge entries");
        FocusSupport.install(saveButton, "Save the knowledge entry");
        FocusSupport.install(clearButton, "Clear the knowledge form");
        FocusSupport.install(previousButton, "Previous page of results");
        FocusSupport.install(nextButton, "Next page of results");
    }

    private void buildTables() {
        knowledgeTable = new KnowledgeTablePart(this, sortChoice);
        conversationTable = new ConversationTablePart(this);
        tableStack.getChildren().setAll(knowledgeTable.table());
        VBox.setVgrow(tableStack, Priority.ALWAYS);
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
        branchImage.setSmooth(true);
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

    public void applyFilter(String filter, boolean favoriteOnly, boolean archiveOnly,
                             String tag) {
        selectedCollection = null;
        applyFilterInternal(filter, favoriteOnly, archiveOnly, tag);
    }

    public void applyCollectionFilter(KnowledgeCollection collection) {
        selectedCollection = collection.getId();
        applyFilterInternal(collection.getName(), false, false, null);
    }

    private void applyFilterInternal(String filter, boolean favoriteOnly, boolean archiveOnly,
                                     String tag) {
        conversationMode = false;
        itemsTab.setSelected(true);
        conversationsTab.setSelected(false);
        tableStack.getChildren().setAll(knowledgeTable.table());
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
        sidebar.showFilter(filter);
        offset = 0;
        sidebar.updateSelection();
        refresh();
    }

    private void setConversationMode(boolean value) {
        conversationMode = value;
        itemsTab.setSelected(!value);
        conversationsTab.setSelected(value);
        offset = 0;
        selectedKnowledge = null;
        selectedHit = null;
        tableStack.getChildren().setAll(value ? conversationTable.table() : knowledgeTable.table());
        sortChoice.setDisable(value);
        narrowFilterChoice.setDisable(value);
        bulkChoice.setDisable(value);
        formCard.setVisible(!value);
        formCard.setManaged(!value);
        newItemButton.setVisible(!value);
        newItemButton.setManaged(!value);
        refresh();
    }

    public void refresh() {
        if (requestRunning) {
            pendingRefresh = true;
            return;
        }
        requestRunning = true;
        clearStatus();
        String term = queryField.getText() == null ? "" : queryField.getText().trim();
        boolean accepted = background.execute(new LibraryRefreshTask(state, collections,
            this, term, conversationMode, favoritesOnly, archivedOnly, selectedTag, sortKey(),
            oldestFirst, offset, selectedCollection));
        if (!accepted) {
            requestRunning = false;
            showError("Library is busy. Try again in a moment.");
        }
    }

    public void applyKnowledgePage(List<KnowledgeItem> items, int count, int itemCount,
                                    int favoriteCount, int archivedCount, List<String> tags,
                                    List<KnowledgeCollection> collectionList,
                                    List<Integer> collectionCounts) {
        requestRunning = false;
        UUID previousSelection = selectedKnowledge == null ? null : selectedKnowledge.getId();
        currentResultCount = count;
        knowledgeTable.rows().setAll(items);
        conversationTable.rows().clear();
        totalValue.setText(Integer.toString(itemCount));
        favoriteValue.setText(Integer.toString(favoriteCount));
        tagValue.setText(Integer.toString(tags.size()));
        sidebar.updateCounts(itemCount, favoriteCount, archivedCount);
        sidebar.rebuildTags(tags);
        sidebar.rebuildCollections(collectionList, collectionCounts);
        updatePagination(count, items.size());
        clearStatus();
        if (previousSelection != null) {
            KnowledgeItem reloaded = knowledgeTable.findRow(previousSelection);
            if (reloaded != null) {
                selectedKnowledge = reloaded;
                knowledgeTable.table().getSelectionModel().select(reloaded);
            } else {
                selectedKnowledge = null;
            }
        }
        runPendingRefresh();
    }

    public void applyConversationPage(List<SearchHit> hits, String term) {
        requestRunning = false;
        UUID previousSelection = selectedHit == null ? null : selectedHit.getMessageId();
        boolean hasMore = hits.size() > PAGE_SIZE;
        ArrayList<SearchHit> visibleHits = new ArrayList<SearchHit>();
        int count = Math.min(PAGE_SIZE, hits.size());
        for (int index = 0; index < count; index++) {
            visibleHits.add(hits.get(index));
        }
        conversationTable.rows().setAll(visibleHits);
        knowledgeTable.rows().clear();
        currentResultCount = visibleHits.size();
        pageStatus.setText(visibleHits.isEmpty() ? "No matching messages"
            : "Page " + (offset / PAGE_SIZE + 1) + " · " + visibleHits.size() + " messages");
        previousButton.setDisable(offset <= 0);
        nextButton.setDisable(!hasMore);
        clearStatus();
        if (previousSelection != null) {
            SearchHit reloaded = conversationTable.findHit(previousSelection);
            if (reloaded != null) {
                selectedHit = reloaded;
                conversationTable.table().getSelectionModel().select(reloaded);
            } else {
                selectedHit = null;
            }
        }
        runPendingRefresh();
    }

    public void failRequest(RuntimeException error) {
        requestRunning = false;
        String message = error.getMessage();
        showError("Could not load the library: "
            + (message == null ? error.getClass().getSimpleName() : message));
        runPendingRefresh();
    }

    private void runPendingRefresh() {
        if (pendingRefresh) {
            pendingRefresh = false;
            refresh();
        }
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
        final List<String> tags = LibraryText.parseTags(tagsField.getText());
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

    public void editItem(KnowledgeItem item) {
        knowledgeTable.table().getSelectionModel().select(item);
        selectedKnowledge = item;
        editSelected();
    }

    public void favoriteItem(KnowledgeItem item) {
        knowledgeTable.table().getSelectionModel().select(item);
        selectedKnowledge = item;
        toggleFavorite();
    }

    public void archiveItem(KnowledgeItem item) {
        knowledgeTable.table().getSelectionModel().select(item);
        selectedKnowledge = item;
        toggleArchive();
    }

    public void deleteItem(KnowledgeItem item) {
        knowledgeTable.table().getSelectionModel().select(item);
        selectedKnowledge = item;
        deleteSelected();
    }

    public void knowledgeSelected(KnowledgeItem item) {
        selectedKnowledge = item;
        selectedHit = null;
    }

    public void saveConversation() {
        saveConversationHit();
    }

    public void hitSelected(SearchHit hit) {
        selectedHit = hit;
        selectedKnowledge = null;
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
        tagsField.setText(LibraryText.joinTags(selectedKnowledge.getTags()));
        saveButton.setText("Save changes");
        formCard.setTitle("Edit knowledge");
        titleField.requestFocus();
    }

    public void clearForm() {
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
        confirm.initOwner(ownerWindow());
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
                final String title = LibraryText.makeTitle(body, found.getRole());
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

    public void showKnowledge(KnowledgeItem item) {
        if (item == null) {
            return;
        }
        selectedKnowledge = item;
        selectedHit = null;
        dialogs.showKnowledge(item);
    }

    public void showConversation(SearchHit hit) {
        if (hit == null) {
            return;
        }
        selectedHit = hit;
        selectedKnowledge = null;
        dialogs.showConversation(hit);
    }
    private void importFiles() {
        transfer.importFiles();
    }

    private void exportLibrary() {
        transfer.exportLibrary();
    }
    public void submit(String activity, LibraryBackground.Work work) {
        background.submit(activity, work, this);
    }
    private void clearStatus() {
        Ui.setStatus(status, "");
        status.setVisible(false);
        status.setManaged(false);
    }

    public void showError(String message) {
        Ui.setStatusError(status, message);
        status.setVisible(true);
        status.setManaged(true);
    }

    public void showSuccess(String message) {
        Ui.setStatusSuccess(status, message);
        status.setVisible(true);
        status.setManaged(true);
    }

    public void clearKnowledgeSelection() {
        selectedKnowledge = null;
    }

    public UUID selectedCollection() {
        return selectedCollection;
    }

    public List<KnowledgeCollection> currentCollections() {
        return sidebar.collections();
    }

    public String activeFilter() {
        return activeFilter;
    }

    public String selectedTag() {
        return selectedTag;
    }

    public Window ownerWindow() {
        return root.getScene() == null ? null : root.getScene().getWindow();
    }

    private interface Work extends LibraryBackground.Work {
    }
}
