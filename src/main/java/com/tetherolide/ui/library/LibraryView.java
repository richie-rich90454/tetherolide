package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
    private Button newItemButton;
    private UUID selectedCollection;
    private final VBox mainWorkspace = new VBox(8);
    private final VBox editorRail = new VBox(12);
    private final HBox columns = new HBox(16);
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
    private final Button clearButton = libraryButton("Cancel", "ghost-button", "cancel-editor");
    private final Button previousButton = libraryButton("Previous", "subtle-button", "previous");
    private final Button nextButton = libraryButton("Next", "subtle-button", "next");
    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton itemsTab = new ToggleButton("All items");
    private final ToggleButton conversationsTab = new ToggleButton("Conversations");
    private final MenuButton sortChoice = new MenuButton("Sort");
    private Label editorTitle;
    private Label editorError;
    private String baselineTitle = "";
    private String baselineSource = "";
    private String baselineTags = "";
    private String baselineContent = "";
    private boolean oldestFirst;
    private KnowledgeTablePart knowledgeTable;
    private ConversationTablePart conversationTable;
    private final StackPane tableStack = new StackPane();
    private boolean conversationMode;
    private boolean favoritesOnly;
    private boolean archivedOnly;
    private String selectedTag;
    private int offset;
    private int currentResultCount;
    private boolean requestRunning;
    private boolean pendingRefresh;
    private KnowledgeItem selectedKnowledge;
    private KnowledgeItem editingItem;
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
        columns.getChildren().add(editorRail);
        HBox.setHgrow(mainWorkspace, Priority.ALWAYS);
        HBox.setHgrow(editorRail, Priority.NEVER);
        mainWorkspace.setMinWidth(0);
        root.setLeft(sidebar.node());
        BorderPane.setMargin(root.getLeft(), new Insets(0, 18, 0, 0));
        this.chrome = new LibraryChrome(root, queryField);
        chrome.install();
        root.addEventFilter(KeyEvent.KEY_PRESSED, new EditorKeyHandler());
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
        } else if ("cancel-editor".equals(command)) {
            closeEditor();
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
            if (conversationMode) {
                setConversationMode(false);
            }
            if (closeEditor()) {
                openEditor(false);
            }
        } else if ("conversation-action".equals(command)) {
            setConversationMode(true);
            queryField.requestFocus();
        }
    }

    private void buildControls() {
        queryField.getStyleClass().add("search-field");
        queryField.setPromptText("Search title, tag or content");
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
        sortChoice.setPrefWidth(96);
        narrowFilterChoice = sidebar.narrowFilterChoice();
        narrowFilterChoice.setPrefWidth(116);
        FocusSupport.install(queryField, "Search saved knowledge and conversations");
        FocusSupport.install(sortChoice, "Sort knowledge entries");
        FocusSupport.install(narrowFilterChoice, "Filter knowledge entries");
        FocusSupport.install(saveButton, "Save the knowledge entry");
        FocusSupport.install(clearButton, "Cancel editing");
        FocusSupport.install(previousButton, "Previous page of results");
        FocusSupport.install(nextButton, "Next page of results");
    }

    private void buildTables() {
        knowledgeTable = new KnowledgeTablePart(this);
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
                updateSortIndicator();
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
                updateSortIndicator();
                refresh();
            }
        });
        return item;
    }

    private void updateSortIndicator() {
        if (knowledgeTable != null) {
            knowledgeTable.updateSortIndicator(activeSort, oldestFirst);
        }
    }

    private void buildWorkspace() {
        HBox header = buildWorkspaceHeader();
        HBox toolbar = buildWorkspaceToolbar();
        VBox results = buildWorkspaceResults();
        mainWorkspace.getChildren().setAll(header, toolbar, results);
        VBox.setVgrow(results, Priority.ALWAYS);
        buildEditorInspector();
    }

    private HBox buildWorkspaceHeader() {
        Label title = new Label("Knowledge Library");
        title.getStyleClass().add("chat-title");
        Label shortcut = new Label("Ctrl K");
        shortcut.getStyleClass().add("library-search-shortcut");
        shortcut.setAccessibleText("Keyboard shortcut: Ctrl K");
        HBox searchControl = new HBox(8, AppIcons.create("search"), queryField, shortcut);
        searchControl.getStyleClass().add("library-search-control");
        searchControl.setAlignment(Pos.CENTER_LEFT);
        queryField.getStyleClass().add("library-search-input");
        queryField.setPrefWidth(280);
        queryField.setMinWidth(90);
        HBox.setHgrow(searchControl, Priority.ALWAYS);

        MenuButton overflow = new MenuButton("", AppIcons.create("more"));
        overflow.getStyleClass().add("nav-more");
        overflow.getItems().setAll(
            commandItem("New entry", "add"),
            commandItem("Import files...", "import"),
            commandItem("From conversation", "conversation-action"),
            commandItem("Export library...", "export"),
            new javafx.scene.control.SeparatorMenuItem(),
            commandItem("Refresh", "refresh"),
            new javafx.scene.control.SeparatorMenuItem(),
            commandItem("Edit selected", "edit"),
            commandItem("Toggle favorite", "favorite"),
            commandItem("Archive or restore", "archive"),
            commandItem("Delete selected", "delete"));
        overflow.setAccessibleText("More library actions");
        FocusSupport.install(overflow, "More library actions");

        newItemButton = libraryButton("Add", "primary-button", "add");
        newItemButton.setGraphic(AppIcons.create("plus"));
        newItemButton.setAccessibleText("Add knowledge");
        FocusSupport.install(newItemButton, "Add knowledge");

        HBox header = new HBox(8, title, Ui.spacer(), searchControl, narrowFilterChoice,
            sortChoice, overflow, newItemButton);
        header.getStyleClass().add("library-header");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private HBox buildWorkspaceToolbar() {
        itemsTab.setMinWidth(76);
        conversationsTab.setMinWidth(96);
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
        bulkChoice.setAccessibleText("Actions for selected entries");
        FocusSupport.install(bulkChoice, "Actions for selected entries");
        knowledgeTable.table().getSelectionModel().getSelectedItems().addListener(
            new SelectionCountListener());
        HBox toolbar = new HBox(6, itemsTab, conversationsTab, bulkChoice, Ui.spacer(),
            previousButton, nextButton);
        toolbar.getStyleClass().add("tool-bar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        return toolbar;
    }

    private VBox buildWorkspaceResults() {
        status.getStyleClass().add("library-status");
        status.setAccessibleRole(AccessibleRole.TEXT);
        pageStatus.setAccessibleRole(AccessibleRole.TEXT);
        status.setVisible(false);
        status.setManaged(false);
        HBox stats = new HBox(14, statistic("Items", totalValue),
            statistic("Favorites", favoriteValue), statistic("Tags", tagValue));
        stats.setAlignment(Pos.CENTER_RIGHT);
        stats.getStyleClass().add("library-statistics");
        HBox footer = new HBox(10, pageStatus, Ui.spacer(), stats);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("library-status");
        VBox results = new VBox(0, tableStack, footer, status);
        results.getStyleClass().add("library-results");
        VBox.setVgrow(tableStack, Priority.ALWAYS);
        return results;
    }

    private void buildEditorInspector() {
        editorTitle = new Label("Add knowledge");
        editorTitle.getStyleClass().add("section-heading");
        Button closeButton = libraryButton("Close", "ghost-button", "cancel-editor");
        HBox heading = new HBox(8, editorTitle, Ui.spacer(), closeButton);
        heading.setAlignment(Pos.CENTER_LEFT);

        editorError = new Label("");
        editorError.getStyleClass().addAll("label-muted", "status-error");
        editorError.setWrapText(true);
        editorError.setVisible(false);
        editorError.setManaged(false);

        VBox titleRow = field("Title", titleField, false);
        VBox sourceRow = field("Source", sourceField, false);
        VBox tagsRow = field("Tags", tagsField, false);
        VBox contentRow = field("Content", contentField, true);
        contentField.setPrefRowCount(12);
        contentField.setMinHeight(140);

        HBox actions = new HBox(8, Ui.spacer(), clearButton, saveButton);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox panel = new VBox(10, heading, titleRow, sourceRow, tagsRow, contentRow,
            editorError, actions);
        panel.getStyleClass().addAll("card", "library-rail-card", "library-form");
        editorRail.getChildren().setAll(panel);
        VBox.setVgrow(panel, Priority.ALWAYS);
        editorRail.setPrefWidth(320);
        editorRail.setMinWidth(280);
        editorRail.setMaxWidth(360);
        editorRail.setVisible(false);
        editorRail.setManaged(false);
    }

    private VBox field(String text, javafx.scene.Node control, boolean grow) {
        Label label = new Label(text);
        label.getStyleClass().add("library-field-label");
        label.setLabelFor(control);
        VBox row = new VBox(3, label, control);
        if (grow) {
            VBox.setVgrow(control, Priority.ALWAYS);
            VBox.setVgrow(row, Priority.ALWAYS);
        }
        return row;
    }

    private HBox statistic(String label, Label value) {
        value.getStyleClass().add("library-stat-value");
        Label caption = new Label(label);
        caption.getStyleClass().add("library-stat-label");
        HBox box = new HBox(4, caption, value);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("library-stat");
        return box;
    }

    private void openEditor(boolean edit) {
        if (!edit) {
            resetFields();
        }
        editing = edit;
        editingItem = edit ? selectedKnowledge : null;
        editorTitle.setText(edit ? "Edit knowledge" : "Add knowledge");
        saveButton.setText(edit ? "Save changes" : "Save");
        setEditorError("");
        captureBaseline();
        editorRail.setVisible(true);
        editorRail.setManaged(true);
        if (edit) {
            contentField.requestFocus();
        } else {
            titleField.requestFocus();
        }
    }

    private boolean closeEditor() {
        if (!editorRail.isVisible()) {
            return true;
        }
        if (hasUnsavedChanges() && !confirmDiscard()) {
            return false;
        }
        clearForm();
        return true;
    }

    private boolean hasUnsavedChanges() {
        return !LibraryText.sameText(baselineTitle, titleField.getText())
            || !LibraryText.sameText(baselineSource, sourceText())
            || !LibraryText.sameText(baselineTags, tagsField.getText())
            || !LibraryText.sameText(baselineContent, contentField.getText());
    }

    private void captureBaseline() {
        baselineTitle = titleField.getText() == null ? "" : titleField.getText();
        baselineSource = sourceText();
        baselineTags = tagsField.getText() == null ? "" : tagsField.getText();
        baselineContent = contentField.getText() == null ? "" : contentField.getText();
    }

    private boolean confirmDiscard() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Discard changes");
        confirm.setHeaderText("Discard the unsaved knowledge changes?");
        confirm.setContentText("The editor closes and the entry keeps its saved text.");
        confirm.initOwner(ownerWindow());
        ThemeManager.install(confirm, state);
        return confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void setEditorError(String message) {
        if (editorError == null) {
            return;
        }
        boolean visible = message != null && message.length() > 0;
        editorError.setText(visible ? message : "");
        editorError.setVisible(visible);
        editorError.setManaged(visible);
    }

    private String sourceText() {
        String value = sourceField.getEditor().getText();
        return value == null ? "" : value.trim();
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
        if (!closeEditor()) {
            sidebar.updateSelection();
            return;
        }
        conversationMode = false;
        itemsTab.setSelected(true);
        conversationsTab.setSelected(false);
        tableStack.getChildren().setAll(knowledgeTable.table());
        sortChoice.setDisable(false);
        narrowFilterChoice.setDisable(false);
        bulkChoice.setDisable(false);
        newItemButton.setDisable(false);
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
        if (value && !closeEditor()) {
            itemsTab.setSelected(true);
            conversationsTab.setSelected(false);
            return;
        }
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
        newItemButton.setDisable(value);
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
        updateSortIndicator();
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
        pageStatus.setText(LibraryText.pageSummary(offset, pageItems, count));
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
            setEditorError("Add a title or some content before saving.");
            showError("Add a title or some content before saving.");
            return;
        }
        final String itemTitle = title;
        final String itemText = text;
        String rawSource = sourceText();
        final String source = rawSource.length() == 0 ? "text" : rawSource;
        final List<String> tags = LibraryText.parseTags(tagsField.getText());
        final KnowledgeItem editItem = editing ? editingItem : null;
        submit("Saving knowledge entry...", new Work() {
            public void run() {
                if (editItem == null) {
                    state.getKnowledge().add(itemTitle, source, "", itemText, tags);
                } else {
                    editItem.setTitle(itemTitle);
                    editItem.setSourceType(source);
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

    public void sortBy(String key) {
        if (key.equals(activeSort)) {
            oldestFirst = !oldestFirst;
        } else {
            activeSort = key;
            oldestFirst = "title".equals(key) || "source".equals(key);
        }
        offset = 0;
        updateSortIndicator();
        refresh();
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
            showError("Select an entry to edit.");
            return;
        }
        if (!closeEditor()) {
            return;
        }
        KnowledgeItem item = selectedKnowledge;
        titleField.setText(item.getTitle());
        sourceField.setValue(item.getSourceType());
        sourceField.getEditor().setText(item.getSourceType());
        contentField.setText(item.getText());
        tagsField.setText(LibraryText.joinTags(item.getTags()));
        openEditor(true);
    }

    public void clearForm() {
        editing = false;
        editingItem = null;
        resetFields();
        saveButton.setText("Save");
        if (editorTitle != null) {
            editorTitle.setText("Add knowledge");
        }
        setEditorError("");
        editorRail.setVisible(false);
        editorRail.setManaged(false);
    }

    private void resetFields() {
        titleField.clear();
        sourceField.setValue(null);
        sourceField.getEditor().clear();
        contentField.clear();
        tagsField.clear();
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
        if (!closeEditor()) {
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete knowledge entry");
        confirm.setHeaderText("Delete “" + selectedKnowledge.getTitle() + "”? ");
        confirm.setContentText("This removes the entry and its search index.");
        confirm.initOwner(ownerWindow());
        ThemeManager.install(confirm, state);
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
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

    private final class SelectionCountListener
            implements ListChangeListener<KnowledgeItem> {
        public void onChanged(ListChangeListener.Change<? extends KnowledgeItem> change) {
            int count = change.getList().size();
            bulkChoice.setText(count == 0 ? "Bulk" : "Bulk (" + count + ")");
        }
    }

    private final class EditorKeyHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ESCAPE && editorRail.isVisible()) {
                closeEditor();
                event.consume();
            } else if (!event.isShortcutDown()) {
                return;
            } else if (event.getCode() == KeyCode.S
                    || event.getCode() == KeyCode.ENTER) {
                if (editorRail.isVisible()) {
                    saveForm();
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.N) {
                if (conversationMode) {
                    setConversationMode(false);
                }
                if (closeEditor()) {
                    openEditor(false);
                }
                event.consume();
            } else if (event.getCode() == KeyCode.E) {
                editSelected();
                event.consume();
            } else if (event.getCode() == KeyCode.F) {
                queryField.requestFocus();
                queryField.selectAll();
                event.consume();
            }
        }
    }

    private interface Work extends LibraryBackground.Work {
    }
}
