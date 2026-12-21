package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.knowledge.KnowledgeCollection;
import com.tetherolide.knowledge.KnowledgeCollectionRepository;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.search.SearchHit;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.accessibility.Shortcuts;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Knowledge workspace for saved material and indexed conversation messages. */
public final class LibraryView implements LibraryBackground.ErrorSink,
        LibraryDialogs.Host, LibraryTransfer.Host, LibraryBulk.Host,
        LibrarySidebar.Host, LibraryPageController.Host, LibraryEditor.Host {

    /** Below this width the header wraps and the editor rail takes over the workspace. */
    static final double NARROW_WIDTH = 820;

    private final AppState state;
    private final KnowledgeCollectionRepository collections;
    private final LibraryBackground background = new LibraryBackground();
    private final LibraryDialogs dialogs;
    private final LibraryTransfer transfer;
    private final LibraryBulk bulk;
    private final LibrarySidebar sidebar;
    private final LibraryChrome chrome;
    private final LibraryEditor editor;
    private final LibraryPageController page;
    private final BorderPane root = new BorderPane();
    private MenuButton narrowFilterChoice;
    private MenuButton bulkChoice;
    private Button newItemButton;
    private Label headerTitle;
    private HBox searchControl;
    private MenuButton overflowButton;
    private final HBox headerRow = new HBox(8);
    private final FlowPane headerFlow = new FlowPane(8, 6);
    private final VBox headerSlot = new VBox();
    private boolean headerNarrow;
    private boolean headerReady;
    private boolean narrowLayout;
    private Boolean railTakeover;
    private UUID selectedCollection;
    private final VBox mainWorkspace = new VBox(8);
    private final HBox columns = new HBox(16);
    private final TextField queryField = new TextField();
    private final Label status = Ui.status("");
    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton itemsTab = new ToggleButton("All items");
    private final ToggleButton conversationsTab = new ToggleButton("Conversations");
    private final MenuButton sortChoice = new MenuButton("Sort");
    private boolean oldestFirst;
    private boolean conversationMode;
    private boolean favoritesOnly;
    private boolean archivedOnly;
    private String selectedTag;
    private KnowledgeItem selectedKnowledge;
    private SearchHit selectedHit;
    private String activeFilter = "All items";
    private String activeSort = "updated";
    private String activeSortLabel = "Recently updated";

    public LibraryView(AppState stateValue) {
        this.state = stateValue;
        this.collections = new KnowledgeCollectionRepository(stateValue.getDatabase());
        this.sidebar = new LibrarySidebar(stateValue, collections, this);
        this.dialogs = new LibraryDialogs(stateValue, background, this, this);
        this.transfer = new LibraryTransfer(stateValue, collections, background, this, this);
        this.editor = new LibraryEditor(stateValue, this);
        this.page = new LibraryPageController(stateValue, collections, background, sidebar, this);
        buildControls();
        page.build();
        this.bulk = new LibraryBulk(stateValue, collections, page.knowledgeTable(), background,
            this, this);
        buildWorkspace();
        root.getStyleClass().add("library-root");
        root.setCenter(columns);
        columns.getStyleClass().add("library-columns");
        mainWorkspace.setMinWidth(0);
        root.setLeft(sidebar.node());
        BorderPane.setMargin(root.getLeft(), new Insets(0, 18, 0, 0));
        this.chrome = new LibraryChrome(root, queryField);
        chrome.install();
        root.widthProperty().addListener(new WidthListener());
        editor.rail().visibleProperty().addListener(new RailVisibilityListener());
        applyWidth(root.getWidth());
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
        if ("refresh".equals(command)) {
            refresh();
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
            if (editor.close()) {
                editor.openNew();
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
        narrowFilterChoice = sidebar.narrowFilterChoice();
        FocusSupport.install(queryField, "Search saved knowledge and conversations");
        FocusSupport.install(sortChoice, "Sort knowledge entries");
        FocusSupport.install(narrowFilterChoice, "Filter knowledge entries");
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
                page.resetOffset();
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
                page.resetOffset();
                updateSortIndicator();
                refresh();
            }
        });
        return item;
    }

    public void updateSortIndicator() {
        page.knowledgeTable().updateSortIndicator(activeSort, oldestFirst);
    }

    private void buildWorkspace() {
        Node header = buildWorkspaceHeader();
        HBox toolbar = buildWorkspaceToolbar();
        VBox results = buildWorkspaceResults();
        mainWorkspace.getChildren().setAll(header, toolbar, results);
        VBox.setVgrow(results, Priority.ALWAYS);
    }

    private Node buildWorkspaceHeader() {
        headerTitle = new Label("Knowledge Library");
        headerTitle.getStyleClass().add("chat-title");
        String modifier = Shortcuts.displayName();
        Label shortcut = new Label(modifier + " K");
        shortcut.getStyleClass().add("library-search-shortcut");
        shortcut.setAccessibleText("Keyboard shortcut: " + modifier + " K");
        shortcut.setMinWidth(Region.USE_PREF_SIZE);
        Tooltip.install(shortcut, new Tooltip("Focus search (" + modifier + " K)"));
        searchControl = new HBox(8, AppIcons.create("search"), queryField, shortcut);
        searchControl.getStyleClass().add("library-search-control");
        searchControl.setAlignment(Pos.CENTER_LEFT);
        queryField.getStyleClass().add("library-search-input");
        queryField.setMinWidth(90);
        HBox.setHgrow(queryField, Priority.ALWAYS);
        HBox.setHgrow(searchControl, Priority.ALWAYS);

        overflowButton = new MenuButton("", AppIcons.create("more"));
        overflowButton.getStyleClass().add("nav-more");
        overflowButton.getItems().setAll(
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
        overflowButton.setAccessibleText("More library actions");
        overflowButton.setTooltip(new Tooltip("More library actions"));
        FocusSupport.install(overflowButton, "More library actions");

        newItemButton = libraryButton("Add", "primary-button", "add");
        newItemButton.setGraphic(AppIcons.create("plus"));
        newItemButton.setAccessibleText("Add knowledge");
        newItemButton.setTooltip(new Tooltip("Add knowledge"));
        FocusSupport.install(newItemButton, "Add knowledge");

        narrowFilterChoice.setTooltip(new Tooltip("Filter knowledge entries"));
        sortChoice.setTooltip(new Tooltip("Sort knowledge entries"));

        headerRow.getStyleClass().add("library-header");
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerFlow.getStyleClass().add("library-header");
        headerFlow.setAlignment(Pos.CENTER_LEFT);
        headerSlot.getChildren().setAll(headerRow);
        applyHeaderLayout(false);
        return headerSlot;
    }

    private void applyHeaderLayout(boolean narrow) {
        headerRow.getChildren().clear();
        headerFlow.getChildren().clear();
        if (narrow) {
            headerFlow.getChildren().addAll(headerTitle, searchControl, narrowFilterChoice,
                sortChoice, overflowButton, newItemButton);
            headerSlot.getChildren().setAll(headerFlow);
        } else {
            headerRow.getChildren().addAll(headerTitle, Ui.spacer(), searchControl,
                narrowFilterChoice, sortChoice, overflowButton, newItemButton);
            headerSlot.getChildren().setAll(headerRow);
        }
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
        page.knowledgeTable().table().getSelectionModel().getSelectedItems().addListener(
            new SelectionCountListener());
        HBox toolbar = new HBox(6, itemsTab, conversationsTab, bulkChoice, Ui.spacer(),
            page.previousButton(), page.nextButton());
        toolbar.getStyleClass().add("tool-bar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        return toolbar;
    }

    private VBox buildWorkspaceResults() {
        status.getStyleClass().add("library-status");
        status.setAccessibleRole(AccessibleRole.TEXT);
        status.setVisible(false);
        status.setManaged(false);
        HBox footer = new HBox(10, page.pageStatus(), Ui.spacer(), page.statistics());
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("library-status");
        VBox results = new VBox(0, page.tableStack(), footer, status);
        results.getStyleClass().add("library-results");
        VBox.setVgrow(page.tableStack(), Priority.ALWAYS);
        return results;
    }

    /** Reflows the header and the editor rail for the current workspace width. */
    private void applyWidth(double width) {
        narrowLayout = width > 0 && width < NARROW_WIDTH;
        editor.setCompact(narrowLayout);
        if (!headerReady || headerNarrow != narrowLayout) {
            headerReady = true;
            headerNarrow = narrowLayout;
            applyHeaderLayout(narrowLayout);
        }
        updateColumns();
    }

    private void updateColumns() {
        boolean takeover = narrowLayout && editor.isVisible();
        if (railTakeover != null && railTakeover.booleanValue() == takeover) {
            return;
        }
        railTakeover = Boolean.valueOf(takeover);
        columns.getChildren().clear();
        if (takeover) {
            // Narrow: the editor replaces the list instead of squeezing beside it.
            columns.getChildren().add(editor.rail());
            HBox.setHgrow(editor.rail(), Priority.ALWAYS);
        } else {
            columns.getChildren().add(mainWorkspace);
            columns.getChildren().add(editor.rail());
            HBox.setHgrow(mainWorkspace, Priority.ALWAYS);
            HBox.setHgrow(editor.rail(), Priority.NEVER);
        }
    }

    private final class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldWidth, Number newWidth) {
            applyWidth(newWidth.doubleValue());
        }
    }

    private final class RailVisibilityListener implements ChangeListener<Boolean> {
        public void changed(ObservableValue<? extends Boolean> source,
                            Boolean oldValue, Boolean newValue) {
            updateColumns();
        }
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
        if (!editor.close()) {
            sidebar.updateSelection();
            return;
        }
        conversationMode = false;
        itemsTab.setSelected(true);
        conversationsTab.setSelected(false);
        page.showItemsTable();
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
        page.resetOffset();
        sidebar.updateSelection();
        refresh();
    }

    private void setConversationMode(boolean value) {
        if (value && !editor.close()) {
            itemsTab.setSelected(true);
            conversationsTab.setSelected(false);
            return;
        }
        conversationMode = value;
        itemsTab.setSelected(!value);
        conversationsTab.setSelected(value);
        page.resetOffset();
        selectedKnowledge = null;
        selectedHit = null;
        if (value) {
            page.showConversationsTable();
        } else {
            page.showItemsTable();
        }
        sortChoice.setDisable(value);
        narrowFilterChoice.setDisable(value);
        bulkChoice.setDisable(value);
        newItemButton.setDisable(value);
        refresh();
    }

    public void refresh() {
        page.refresh();
    }

    public void resetAndRefresh() {
        page.resetOffset();
        refresh();
    }

    public String queryText() {
        return queryField.getText() == null ? "" : queryField.getText().trim();
    }

    public boolean conversationMode() {
        return conversationMode;
    }

    public boolean favoritesOnly() {
        return favoritesOnly;
    }

    public boolean archivedOnly() {
        return archivedOnly;
    }

    public boolean oldestFirst() {
        return oldestFirst;
    }

    public UUID selectedKnowledgeId() {
        return selectedKnowledge == null ? null : selectedKnowledge.getId();
    }

    public UUID selectedHitId() {
        return selectedHit == null ? null : selectedHit.getMessageId();
    }

    public void knowledgeRestored(KnowledgeItem item) {
        selectedKnowledge = item;
    }

    public void hitRestored(SearchHit hit) {
        selectedHit = hit;
    }

    public void knowledgeCleared() {
        selectedKnowledge = null;
    }

    public void hitCleared() {
        selectedHit = null;
    }

    public String sortKey() {
        return activeSort;
    }

    public void editItem(KnowledgeItem item) {
        page.knowledgeTable().table().getSelectionModel().select(item);
        selectedKnowledge = item;
        editSelected();
    }

    public void favoriteItem(KnowledgeItem item) {
        page.knowledgeTable().table().getSelectionModel().select(item);
        selectedKnowledge = item;
        toggleFavorite();
    }

    public void archiveItem(KnowledgeItem item) {
        page.knowledgeTable().table().getSelectionModel().select(item);
        selectedKnowledge = item;
        toggleArchive();
    }

    public void deleteItem(KnowledgeItem item) {
        page.knowledgeTable().table().getSelectionModel().select(item);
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
        page.resetOffset();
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
        editor.edit(selectedKnowledge);
    }

    public void clearForm() {
        editor.clearForm();
    }

    public void focusAfterEditorClose() {
        javafx.scene.control.TableView<KnowledgeItem> table = page.knowledgeTable().table();
        if (table.getScene() != null) {
            table.requestFocus();
        } else if (newItemButton != null && !newItemButton.isDisable()) {
            newItemButton.requestFocus();
        } else {
            queryField.requestFocus();
        }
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
        if (!editor.close()) {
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

    public void clearStatus() {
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
            if (event.getCode() == KeyCode.ESCAPE && editor.isVisible()) {
                editor.close();
                event.consume();
            } else if (!event.isShortcutDown()) {
                return;
            } else if (event.getCode() == KeyCode.S
                    || event.getCode() == KeyCode.ENTER) {
                if (editor.isVisible()) {
                    editor.save();
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.N) {
                if (conversationMode) {
                    setConversationMode(false);
                }
                if (editor.close()) {
                    editor.openNew();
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
