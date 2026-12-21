package com.tetherolide.ui.chat;

import com.tetherolide.app.AppState;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.cache.CacheKeyPlan;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextRequest;
import com.tetherolide.context.ContextRetriever;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.context.IncrementalSummarizer;
import com.tetherolide.context.RetrievedItem;
import com.tetherolide.conversation.advanced.ConversationExporter;
import com.tetherolide.conversation.advanced.ConversationFlags;
import com.tetherolide.conversation.advanced.MessageParts;
import com.tetherolide.conversation.ChatToolRunner;
import com.tetherolide.conversation.ToolMessageContent;
import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ConversationCollection;
import com.tetherolide.domain.MessagePart;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.lab.PromptPreset;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.ToolCall;
import com.tetherolide.provider.ToolCallParser;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.markdown.MarkdownRenderer;
import com.tetherolide.ui.models.ModelsView;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.token.adapters.TokenizerAdapter;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Alert;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Callback;
import javafx.util.Duration;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

abstract class ChatSidebar extends ChatCore {

    void configureSearchAndFilters() {
        chatTitle.getStyleClass().add("chat-title");
        usageLabel.getStyleClass().add("usage-label");
        statusLine.getStyleClass().add("composer-status");
        searchField.getStyleClass().add("search-field");
        searchField.setPromptText("Search conversations");
        searchField.setAccessibleText("Search conversations");
        searchDebounce.setOnFinished(new SearchDebounceHandler());
        searchField.textProperty().addListener(new SearchTextListener());
        conversationFilter.setAccessibleText("Filter conversations");
        collectionFilter.setAccessibleText("Filter conversations by collection");
        conversationList.setAccessibleText("Conversation list");
        conversationFilter.getItems().add(FILTER_ALL);
        conversationFilter.getItems().add(FILTER_PINNED);
        conversationFilter.getItems().add(FILTER_ARCHIVED);
        conversationFilter.getSelectionModel().select(0);
        conversationFilter.getStyleClass().add("combo-box");
        conversationFilter.getSelectionModel().selectedIndexProperty()
            .addListener(new ConversationFilterListener());
        collectionFilter.getStyleClass().add("combo-box");
        collectionFilter.getSelectionModel().selectedIndexProperty()
            .addListener(new CollectionFilterListener());
        loadMoreButton.getStyleClass().addAll("ghost-button", "load-more-button");
        loadMoreButton.setOnAction(new LoadMoreHandler());
        loadMoreButton.setAccessibleText("Load more conversations");
        loadMoreButton.setVisible(false);
        loadMoreButton.setManaged(false);
        conversationList.getStyleClass().add("conversation-list");
        conversationList.setPlaceholder(Ui.muted("No conversations yet."));
        conversationList.setCellFactory(new ConversationCellFactory());
        conversationList.getSelectionModel().selectedIndexProperty()
            .addListener(new ConversationSelectionListener());
    }

    void applyFilter() {
        titles.clear();
        conversationIds.clear();
        conversationIndexById.clear();
        String filter = conversationFilter.getValue();
        String tag = tagFilterField.getText();
        for (int index = 0; index < cachedConversations.size(); index++) {
            Conversation conversation = cachedConversations.get(index);
            // Why: the database already matched the search needle, including message
            // text the title does not contain, so only lifecycle and tag filters run
            // here. The tag filter narrows this loaded page, not the whole store.
            if (conversationMatchesFilter(conversation, filter, lowerTitles.get(index), "")
                    && ConversationTags.matchesTagFilter(conversation, tag)) {
                conversationIndexById.put(conversation.getId(), Integer.valueOf(titles.size()));
                titles.add(conversation.getTitle());
                conversationIds.add(conversation.getId());
            }
        }
    }

    /** Rebuilds the id and lowercase-title indexes whenever the conversation cache changes. */
    void cacheConversations(List<Conversation> conversations) {
        cachedConversations.clear();
        cachedConversations.addAll(conversations);
        conversationById.clear();
        lowerTitles.clear();
        for (int index = 0; index < cachedConversations.size(); index++) {
            Conversation conversation = cachedConversations.get(index);
            conversationById.put(conversation.getId(), conversation);
            lowerTitles.add(normalizedTitle(conversation.getTitle()));
        }
    }

    void selectConversation(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return;
        }
        UUID id = conversationIds.get(index);
        if (unreadConversationIds.remove(id)) {
            conversationList.refresh();
        }
        Conversation conversation = conversationById.get(id);
        if (conversation != null) {
            current = conversation;
        }
        updateHeader();
        openConversationMessages(id);
    }

    class ConversationFilterListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            reloadConversations(0, false);
        }
    }

    class CollectionFilterListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (updatingCollections || newValue == null) {
                return;
            }
            int index = newValue.intValue();
            if (index <= 0 || index > collectionList.size()) {
                activeCollectionId = null;
            } else {
                activeCollectionId = collectionList.get(index - 1).getId();
            }
            reloadConversations(0, false);
        }
    }

    class LoadMoreHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            reloadConversations(cachedConversations.size(), true);
        }
    }

    void hideSidebar() {
        if (rootPane.getDividerPositions().length > 0) {
            savedDivider = rootPane.getDividerPositions()[0];
        }
        rootPane.getItems().remove(sidebarPane);
        sidebarVisible = false;
        conversationsButton.setVisible(true);
        conversationsButton.setManaged(true);
    }

    void showSidebar() {
        if (!rootPane.getItems().contains(sidebarPane)) {
            rootPane.getItems().add(0, sidebarPane);
        }
        sidebarVisible = true;
        double position = savedDivider;
        if (position < 0.1) {
            position = 0.1;
        }
        if (position > 0.5) {
            position = 0.5;
        }
        rootPane.setDividerPositions(position);
        conversationsButton.setVisible(false);
        conversationsButton.setManaged(false);
    }

    class PopulateConversations implements Runnable {
        final List<Conversation> conversations;
        final boolean append;
        final int requestId;

        PopulateConversations(List<Conversation> value, boolean appendValue, int requestIdValue) {
            this.conversations = value;
            this.append = appendValue;
            this.requestId = requestIdValue;
        }

        public void run() {
            if (this.requestId != conversationRequestId) {
                return;
            }
            if (this.append) {
                for (int index = 0; index < this.conversations.size(); index++) {
                    Conversation conversation = this.conversations.get(index);
                    if (conversationById.containsKey(conversation.getId())) {
                        continue;
                    }
                    cachedConversations.add(conversation);
                    conversationById.put(conversation.getId(), conversation);
                    lowerTitles.add(normalizedTitle(conversation.getTitle()));
                }
            } else {
                cacheConversations(this.conversations);
            }
            hasMoreConversations = isFullPage(this.conversations);
            loadMoreButton.setVisible(hasMoreConversations);
            loadMoreButton.setManaged(hasMoreConversations);
            applyFilter();
        }
    }

    /** Captures the current query, filter, and collection on the FX thread. */
    void reloadConversations(int offset, boolean append) {
        String query = boundedSearchQuery(searchField.getText());
        String filter = conversationFilter.getValue();
        Boolean pinned = null;
        Boolean archived = null;
        if (FILTER_PINNED.equals(filter)) {
            pinned = Boolean.TRUE;
        } else if (FILTER_ARCHIVED.equals(filter)) {
            archived = Boolean.TRUE;
        }
        int requestId = ++conversationRequestId;
        submitBackground(new LoadConversations(offset, append, query, pinned, archived,
            activeCollectionId, requestId));
    }

    class LoadConversations implements Runnable {
        final int offset;
        final boolean append;
        final String query;
        final Boolean pinned;
        final Boolean archived;
        final UUID collectionId;
        final int requestId;

        LoadConversations(int offsetValue, boolean appendValue, String queryValue,
                          Boolean pinnedValue, Boolean archivedValue, UUID collectionIdValue,
                          int requestIdValue) {
            this.offset = offsetValue;
            this.append = appendValue;
            this.query = queryValue;
            this.pinned = pinnedValue;
            this.archived = archivedValue;
            this.collectionId = collectionIdValue;
            this.requestId = requestIdValue;
        }

        public void run() {
            try {
                // Why: one SQL path serves every mode; blank queries and collections
                // are delegated inside the repository.
                List<Conversation> page = state.getConversations().searchConversations(
                    PAGE_SIZE, this.offset, this.query, this.pinned, this.archived,
                    this.collectionId);
                Platform.runLater(new PopulateConversations(page, this.append, this.requestId));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load conversations: "
                    + error.getMessage()));
            }
        }
    }

    class PopulateCollections implements Runnable {
        final List<ConversationCollection> collections;

        PopulateCollections(List<ConversationCollection> value) {
            this.collections = value;
        }

        public void run() {
            updatingCollections = true;
            UUID previous = activeCollectionId;
            collectionList.clear();
            collectionList.addAll(this.collections);
            ObservableList<String> names = FXCollections.observableArrayList();
            names.add("All collections");
            int selected = 0;
            for (int index = 0; index < collectionList.size(); index++) {
                ConversationCollection collection = collectionList.get(index);
                names.add(collection.getName());
                if (collection.getId().equals(previous)) {
                    selected = index + 1;
                }
            }
            collectionFilter.setItems(names);
            collectionFilter.getSelectionModel().select(selected);
            activeCollectionId = selected == 0 ? null : collectionList.get(selected - 1).getId();
            updatingCollections = false;
            refreshMoreMenu();
        }
    }

    class PopulateAccounts implements Runnable {
        final List<ProviderAccount> accounts;

        PopulateAccounts(List<ProviderAccount> value) {
            this.accounts = value;
        }

        public void run() {
            accountList.clear();
            accountList.addAll(accounts);
            ObservableList<String> names = FXCollections.observableArrayList();
            for (int index = 0; index < accounts.size(); index++) {
                names.add(accounts.get(index).getDisplayName());
            }
            accountBox.setItems(names);
            if (names.size() > 0) {
                accountBox.getSelectionModel().select(0);
            } else {
                loadingModels = false;
                ArrayList<String> empty = new ArrayList<String>();
                empty.add("(add an account in Providers)");
                ObservableList<String> items = FXCollections.observableArrayList(empty);
                modelBox.setItems(items);
                modelBox.getSelectionModel().select(0);
            }
            initialLoadPending = false;
            updateSendAvailability();
            updateHeader();
            if (accountList.size() == 0) {
                Ui.setStatus(statusLine,
                    "Add a provider account in Providers to start chatting.");
            } else if (!loadingModels && statusLine.getText() != null
                    && statusLine.getText().startsWith("Loading chats")) {
                Ui.setStatus(statusLine, "");
            }
        }
    }

    class ConversationCreated implements Runnable {
        final Conversation conversation;

        ConversationCreated(Conversation value) {
            this.conversation = value;
        }

        public void run() {
            cachedConversations.add(0, conversation);
            conversationById.put(conversation.getId(), conversation);
            lowerTitles.add(0, normalizedTitle(conversation.getTitle()));
            threadConversationId = conversation.getId();
            threadMessages.clear();
            oldestLoadedSequence = 0L;
            hasEarlierMessages = false;
            applyFilter();
            updateHeader();
        }
    }

    class BranchSucceeded implements Runnable {
        final UUID branchId;
        final List<Conversation> conversations;
        final String text;
        final ProviderAccount account;
        final String modelId;

        BranchSucceeded(UUID idValue, List<Conversation> value, String textValue,
                        ProviderAccount accountValue, String modelValue) {
            this.branchId = idValue;
            this.conversations = value;
            this.text = textValue;
            this.account = accountValue;
            this.modelId = modelValue;
        }

        public void run() {
            cacheConversations(conversations);
            searchField.clear();
            applyFilter();
            activeAnswerConversationId = this.branchId;
            Integer index = conversationIndexById.get(this.branchId);
            if (index == null) {
                addToolRow("Could not find the new branch in the sidebar.");
                return;
            }
            pendingAccount = account;
            pendingModelId = modelId;
            pendingText = text;
            pendingBranchId = branchId;
            pendingRegenerate = true;
            // Clearing first makes the selection listener fire for the new branch row.
            conversationList.getSelectionModel().clearSelection();
            conversationList.getSelectionModel().select(index.intValue());
        }
    }

    class MarkUnread implements Runnable {
        final UUID conversationId;

        MarkUnread(UUID value) {
            this.conversationId = value;
        }

        public void run() {
            if (this.conversationId == null) {
                return;
            }
            Conversation selected = current;
            if (selected != null && this.conversationId.equals(selected.getId())) {
                return;
            }
            unreadConversationIds.add(this.conversationId);
            conversationList.refresh();
        }
    }

    class ToggleSidebarHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (sidebarVisible) {
                hideSidebar();
            } else {
                showSidebar();
            }
        }
    }

    class ConversationSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (newValue != null) {
                selectConversation(newValue.intValue());
            }
        }
    }

    class SearchTextListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            // Why: every keystroke would hit the database; wait for a typing pause.
            searchDebounce.playFromStart();
        }
    }

    class SearchDebounceHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            reloadConversations(0, false);
        }
    }

    class TagFilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            applyFilter();
        }
    }

    class SidebarWidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            double width = newValue.doubleValue();
            if (width <= 0) {
                return;
            }
            if (!dividerInitialized) {
                dividerInitialized = true;
                double fraction = SIDEBAR_WIDTH / width;
                if (fraction > 0.15 && fraction < 0.5) {
                    savedDivider = fraction;
                    if (sidebarVisible && rootPane.getDividerPositions().length > 0) {
                        rootPane.setDividerPosition(0, fraction);
                    }
                }
            }
            if (sidebarVisible && rootPane.getDividerPositions().length > 0) {
                savedDivider = rootPane.getDividerPositions()[0];
            }
            boolean compact = width < 900;
            setCompactVisible(presetBox, !compact);
            setCompactVisible(savePresetButton, !compact);
            setCompactVisible(deletePresetButton, !compact);
            setCompactVisible(templateBox, !compact);
            setCompactVisible(saveTemplateButton, !compact);
            setCompactVisible(deleteTemplateButton, !compact);
            usageLabel.setVisible(!compact);
            usageLabel.setManaged(!compact);
            boolean narrow = width < NARROW_WIDTH;
            accountChip.setVisible(!narrow);
            accountChip.setManaged(!narrow);
            modelChip.setVisible(!narrow);
            modelChip.setManaged(!narrow);
            if (width < NARROW_WIDTH && sidebarVisible) {
                hideSidebar();
            } else if (width >= NARROW_WIDTH && !sidebarVisible) {
                showSidebar();
            }
        }
    }

    /** Hides a control on narrow widths only after moving focus somewhere visible. */
    void setCompactVisible(Node node, boolean visible) {
        if (!visible && node.isFocused()) {
            composer.requestFocus();
        }
        node.setVisible(visible);
        node.setManaged(visible);
    }

    class AfterCollectionChange implements Runnable {
        final boolean resetFilter;

        AfterCollectionChange(boolean resetFilterValue) {
            this.resetFilter = resetFilterValue;
        }

        public void run() {
            if (this.resetFilter) {
                activeCollectionId = null;
            }
            submitBackground(new LoadCollectionsTask());
            reloadConversations(0, false);
        }
    }

    class LoadCollectionsTask implements Runnable {
        public void run() {
            try {
                List<ConversationCollection> collections = state.getConversations()
                    .listCollections(200, 0);
                Platform.runLater(new PopulateCollections(collections));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load collections: "
                    + error.getMessage()));
            }
        }
    }

    class RefreshSidebar implements Runnable {
        public void run() {
            reloadConversations(0, false);
        }
    }

    class ConversationCellFactory
            implements Callback<ListView<String>, ListCell<String>> {
        public ListCell<String> call(ListView<String> view) {
            return new ConversationCell();
        }
    }

    class ConversationCell extends ListCell<String> {
        final Label titleLabel = new Label();
        final Label metaLabel = new Label();
        final Label unreadDot = new Label("\u2022");
        final Label pinFlag = new Label("Pinned");
        final Label archiveFlag = new Label("Archived");
        final HBox titleRow = new HBox(6, unreadDot, titleLabel);
        final HBox metaRow = new HBox(6, metaLabel, pinFlag, archiveFlag);
        final VBox row = new VBox(3, titleRow, metaRow);
        final Tooltip tooltip = new Tooltip();

        ConversationCell() {
            getStyleClass().add("conversation-row");
            this.titleRow.setAlignment(Pos.CENTER_LEFT);
            this.titleRow.getStyleClass().add("conversation-title-row");
            this.titleLabel.getStyleClass().add("conversation-title");
            this.titleLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(this.titleLabel, Priority.ALWAYS);
            this.metaRow.setAlignment(Pos.CENTER_LEFT);
            this.metaLabel.getStyleClass().add("conversation-meta");
            this.unreadDot.getStyleClass().add("conversation-unread-dot");
            this.pinFlag.getStyleClass().addAll("conversation-flag", "conversation-flag-pinned");
            this.archiveFlag.getStyleClass().addAll("conversation-flag",
                "conversation-flag-archived");
            this.row.getStyleClass().add("conversation-row-content");
            setText(null);
        }

        public void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                setAccessibleText(null);
                return;
            }
            Conversation conversation = conversationAt(getIndex());
            boolean unread = isUnreadConversation(getIndex());
            boolean pinned = conversation != null && conversation.isPinned();
            boolean archived = conversation != null && conversation.isArchived();
            this.titleLabel.setText(item);
            this.unreadDot.setVisible(unread);
            this.unreadDot.setManaged(unread);
            this.pinFlag.setVisible(pinned);
            this.pinFlag.setManaged(pinned);
            this.archiveFlag.setVisible(archived);
            this.archiveFlag.setManaged(archived);
            this.metaLabel.setText(conversation == null
                ? "" : relativeTime(System.currentTimeMillis(),
                    conversation.getUpdatedAt()));
            this.tooltip.setText(item);
            setTooltip(this.tooltip);
            setAccessibleText(conversationAccessibleText(item, unread, pinned, archived));
            setText(null);
            setGraphic(this.row);
        }
    }

    boolean isUnreadConversation(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return false;
        }
        return unreadConversationIds.contains(conversationIds.get(index));
    }

    Conversation conversationAt(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            // why: the index is outside the loaded conversation list.
            return null;
        }
        return conversationById.get(conversationIds.get(index));
    }
}
