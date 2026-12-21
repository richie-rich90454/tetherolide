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
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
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
import javafx.stage.Window;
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

public class ChatView extends ChatStreaming {

    final MenuItem regenerateItem = new MenuItem("Regenerate last answer");
    final MenuItem importItem = new MenuItem("Import conversation (JSON)");
    private final ChatShortcuts shortcuts;
    final PauseTransition streamFlush =
        new PauseTransition(Duration.millis(STREAM_FLUSH_MILLIS));
    boolean streamFlushPending;
    int streamTextNodes;
    Node focusRestoreTarget;

    @SuppressWarnings("this-escape")
    public ChatView(AppState stateValue) {
        this.state = stateValue;
        this.exporter = state.getConversationExporter();
        this.flags = state.getConversationFlags();
        this.shortcuts = new ChatShortcuts(this);
        configureSearchAndFilters();
        shortcuts.configureComposer();
        composer.textProperty().addListener(new ComposerTextListener());
        configureTagAndThreadSearch();
        configureButtons();
        configureErrorAnnouncements();
        streamFlush.setOnFinished(new StreamFlushHandler());
        configureMenuActions();
        configureContextPanels();
        FocusSupport.install(sendButton, "Send message");
        FocusSupport.install(stopButton, "Stop response");
        FocusSupport.install(moreButton, "More conversation actions");
        FocusSupport.install(conversationsButton, "Toggle conversation list");
        streamingLabel.getStyleClass().add("typing-dot");
        streamingLabel.setVisible(false);
        streamingLabel.setManaged(false);
        refreshMoreMenu();
        Ui.setStatus(statusLine, "Loading chats and accounts...");
        updateSendAvailability();
        reloadConversations(0, false);
        submitBackground(new InitialLoad());
    }

    /** Re-reads accounts, models and conversations when the cached view is shown again. */
    public void refreshOnShow() {
        if (activeListener != null && !activeListener.isComplete()) {
            // A live response owns the composer and account selection; keep it intact.
            return;
        }
        initialLoadPending = true;
        updateSendAvailability();
        Ui.setStatus(statusLine, "Refreshing chats and accounts...");
        reloadConversations(0, false);
        submitBackground(new InitialLoad());
    }

    /**
     * Ctrl/Cmd+Enter from anywhere in the chat: text fields keep the key except the
     * composer, which already handles it. Returns true when the event was handled.
     */
    public boolean handleSendShortcut() {
        return shortcuts.handleSend();
    }

    /** Escape from anywhere in the chat. The composer keeps its own handler. */
    public boolean handleCancelShortcut() {
        return shortcuts.handleCancel();
    }

    private void configureTagAndThreadSearch() {
        tagFilterField.getStyleClass().addAll("search-field", "chat-tag-filter");
        tagFilterField.setPromptText("Filter by tag");
        tagFilterField.setAccessibleText("Filter conversations by tag");
        tagFilterField.textProperty().addListener(new TagFilterListener());
        threadSearchField.getStyleClass().add("search-field");
        threadSearchField.setPromptText("Search this conversation");
        threadSearchField.setAccessibleText("Search this conversation");
        threadSearchField.textProperty().addListener(new ThreadSearchListener());
        previousMatchButton.getStyleClass().addAll("ghost-button", "match-nav-button");
        previousMatchButton.setOnAction(new PreviousMatchHandler());
        FocusSupport.install(previousMatchButton, "Previous search match");
        nextMatchButton.getStyleClass().addAll("ghost-button", "match-nav-button");
        nextMatchButton.setOnAction(new NextMatchHandler());
        FocusSupport.install(nextMatchButton, "Next search match");
        matchCountLabel.getStyleClass().add("label-muted");
    }

    private void configureButtons() {
        conversationsButton.getStyleClass().addAll("ghost-button", "chat-header-button");
        conversationsButton.setTooltip(new Tooltip("Show or hide the conversation list"));
        conversationsButton.setOnAction(new ToggleSidebarHandler());
        conversationsButton.setVisible(false);
        conversationsButton.setManaged(false);
        stopButton.getStyleClass().add("stop-button");
        stopButton.setTooltip(new Tooltip("Stop the response (Escape)"));
        stopButton.setOnAction(new CancelHandler());
        stopButton.setVisible(false);
        stopButton.setManaged(false);
        sendButton.getStyleClass().add("send-button");
        sendButton.setTooltip(new Tooltip("Send (Ctrl+Enter)"));
        sendButton.setOnAction(new SendHandler());
        moreButton.getStyleClass().addAll("ghost-button", "chat-header-button");
        moreButton.setTooltip(new Tooltip("Conversation actions"));
        moreButton.setOnShowing(new MoreMenuOpening());
    }

    private void configureMenuActions() {
        moreButton.getItems().add(regenerateItem);
        moreButton.getItems().add(regenerateWithModelItem);
        moreButton.getItems().add(pinItem);
        moreButton.getItems().add(archiveItem);
        moreButton.getItems().add(editTagsItem);
        moreButton.getItems().add(newCollectionItem);
        moreButton.getItems().add(moveToCollectionItem);
        moreButton.getItems().add(deleteCollectionItem);
        moreButton.getItems().add(compareModelsItem);
        moreButton.getItems().add(exportItem);
        moreButton.getItems().add(exportMarkdownItem);
        moreButton.getItems().add(exportTextItem);
        moreButton.getItems().add(importItem);
        regenerateItem.setOnAction(new RegenerateLastHandler());
        regenerateWithModelItem.setOnAction(new RegenerateWithModelHandler());
        pinItem.setOnAction(new PinHandler());
        archiveItem.setOnAction(new ArchiveHandler());
        editTagsItem.setOnAction(new EditTagsHandler());
        newCollectionItem.setOnAction(new NewCollectionHandler());
        moveToCollectionItem.setOnAction(new MoveToCollectionHandler());
        deleteCollectionItem.setOnAction(new DeleteCollectionHandler());
        compareModelsItem.setOnAction(new CompareModelsHandler());
        exportItem.setOnAction(new ExportHandler());
        exportMarkdownItem.setOnAction(new ExportMarkdownHandler());
        exportTextItem.setOnAction(new ExportTextHandler());
        importItem.setOnAction(new ImportHandler());
    }

    public Parent root() {
        if (rootPane != null) {
            return rootPane;
        }
        rootPane = new SplitPane();
        sidebarPane = buildSidebar();
        sidebarPane.setPrefWidth(SIDEBAR_WIDTH);
        SplitPane.setResizableWithParent(sidebarPane, false);
        rootPane.getItems().add(sidebarPane);
        rootPane.getItems().add(buildCenter());
        rootPane.setDividerPositions(savedDivider);
        rootPane.widthProperty().addListener(new SidebarWidthListener());
        return rootPane;
    }

    private VBox buildSidebar() {
        VBox box = new VBox(8);
        box.getStyleClass().add("chat-sidebar");
        Label heading = new Label("Conversations");
        heading.getStyleClass().add("section-label");
        Button newChat = new Button("New chat", AppIcons.create("plus"));
        newChat.getStyleClass().add("primary-button");
        newChat.setMaxWidth(Double.MAX_VALUE);
        newChat.setOnAction(new NewConversationHandler());
        FocusSupport.install(newChat, "New chat");

        HBox filterRow = new HBox(6, conversationFilter, collectionFilter);
        filterRow.getStyleClass().add("chat-filter-row");
        HBox.setHgrow(conversationFilter, Priority.ALWAYS);
        HBox.setHgrow(collectionFilter, Priority.ALWAYS);
        conversationFilter.setMaxWidth(Double.MAX_VALUE);
        collectionFilter.setMaxWidth(Double.MAX_VALUE);

        box.getChildren().add(heading);
        box.getChildren().add(newChat);
        box.getChildren().add(searchField);
        box.getChildren().add(filterRow);
        box.getChildren().add(tagFilterField);
        box.getChildren().add(conversationList);
        box.getChildren().add(loadMoreButton);
        VBox.setVgrow(conversationList, Priority.ALWAYS);
        return box;
    }

    private Parent buildCenter() {
        configureThreadScroll();
        HBox threadSearchBar = buildThreadSearchBar();
        HBox header = buildHeader();
        VBox bar = buildComposerBar();
        HBox composerWrapper = buildComposerWrapper(bar);

        VBox center = new VBox(header, threadSearchBar, contextPanel, instructionPanel,
            messageScroll, composerWrapper);
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        showEmptyState();
        return center;
    }

    private HBox buildHeader() {
        HBox header = new HBox(10);
        header.getStyleClass().add("chat-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().add(conversationsButton);
        header.getChildren().add(chatTitle);
        header.getChildren().add(Ui.spacer());
        header.getChildren().add(accountChip);
        header.getChildren().add(modelChip);
        header.getChildren().add(contextButton);
        header.getChildren().add(instructionButton);
        header.getChildren().add(moreButton);
        return header;
    }

    private HBox buildComposerWrapper(VBox bar) {
        composerAttachments.getStyleClass().add("composer-attachments");
        composerAttachments.setVisible(false);
        composerAttachments.setManaged(false);
        VBox composerBox = new VBox(6, composer, composerAttachments, statusLine, bar);
        composerBox.getStyleClass().add("composer");
        composerBox.setMaxWidth(COMPOSER_WIDTH);
        composerBox.setMinWidth(0);
        composer.setOnDragOver(new ComposerDragOverHandler());
        composer.setOnDragDropped(new ComposerDropHandler());
        composerBox.setOnDragOver(new ComposerDragOverHandler());
        composerBox.setOnDragDropped(new ComposerDropHandler());
        HBox composerWrapper = new HBox(composerBox);
        composerWrapper.getStyleClass().add("composer-wrapper");
        composerWrapper.setAlignment(Pos.CENTER);
        return composerWrapper;
    }

    void updateToolAvailability() {
        int index = modelBox.getSelectionModel().getSelectedIndex();
        ModelCapabilities capabilities = null;
        if (index >= 0 && index < modelList.size()) {
            capabilities = modelList.get(index).getCapabilities();
        }
        if (capabilities != null && capabilities.isToolsKnown()) {
            workspaceTools.setSelected(capabilities.isTools());
            workspaceTools.setDisable(!capabilities.isTools());
            return;
        }
        workspaceTools.setSelected(false);
        workspaceTools.setDisable(index < 0 || index >= modelList.size());
    }

    void submitBackground(Runnable task) {
        try {
            state.getExecutor().submit(task);
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(statusLine,
                "Background work is at capacity. Try again when the current work finishes.");
        }
    }

    void refreshMoreMenu() {
        boolean busy = activeListener != null && !activeListener.isComplete();
        boolean hasConversation = current != null;
        boolean canRegenerate = hasConversation && lastUserId != null
            && lastUserPrompt.length() > 0;
        regenerateItem.setDisable(busy || !canRegenerate);
        regenerateWithModelItem.setDisable(busy || !canRegenerate);
        editTagsItem.setDisable(!hasConversation);
        pinItem.setDisable(!hasConversation);
        archiveItem.setDisable(!hasConversation);
        moveToCollectionItem.setDisable(!hasConversation || collectionList.size() == 0);
        deleteCollectionItem.setDisable(activeCollectionId == null);
        exportItem.setDisable(!hasConversation);
        exportMarkdownItem.setDisable(!hasConversation);
        exportTextItem.setDisable(!hasConversation);
    }

    private void setStreaming(boolean streaming) {
        streamingActive = streaming;
        boolean sendHadFocus = sendButton.isFocused();
        sendButton.setDisable(streaming);
        updateSendAvailability();
        stopButton.setVisible(streaming);
        stopButton.setManaged(streaming);
        streamingLabel.setVisible(streaming);
        streamingLabel.setManaged(streaming);
        refreshMoreMenu();
        if (streaming) {
            streamingLabel.setAccessibleText("Assistant response streaming");
            statusLine.setAccessibleText("Thinking");
            Ui.setStatus(statusLine, "Thinking...");
            if (sendHadFocus) {
                focusRestoreTarget = sendButton;
                if (!stopButton.isDisable()) {
                    stopButton.requestFocus();
                } else {
                    composer.requestFocus();
                }
            }
        } else {
            streamingLabel.setAccessibleText("Assistant response finished");
            statusLine.setAccessibleText("Response complete");
            Ui.setStatus(statusLine, lastUsageText);
            Node restore = focusRestoreTarget;
            focusRestoreTarget = null;
            if (restore != null && !restore.isDisable()) {
                restore.requestFocus();
            }
        }
    }

    private void updateUsageStatus(TokenUsage usage) {
        if (usage == null) {
            return;
        }
        String text = "Prompt: " + usage.getPromptTokens()
            + "  Completion: " + usage.getCompletionTokens()
            + "  Cached: " + usage.getCachedTokens();
        usageLabel.setText(text);
        lastUsageText = "Tokens: prompt " + usage.getPromptTokens()
            + ", completion " + usage.getCompletionTokens()
            + ", cached " + usage.getCachedTokens();
        if (activeListener == null || activeListener.isComplete()) {
            Ui.setStatus(statusLine, lastUsageText);
        }
    }

    void send() {
        String text = composer.getText().trim();
        if (activeListener != null && !activeListener.isComplete()) {
            // The draft stays in the composer; Stop or Escape ends the current response.
            composer.setAccessibleHelp(
                "A response is still streaming. Press Stop or Escape first.");
            Ui.setStatus(statusLine, "A response is still streaming. Press Stop or Escape first.");
            return;
        }
        if (text.length() == 0) {
            composer.setAccessibleHelp("Type a message to send.");
            Ui.setStatus(statusLine, "Type a message to send.");
            return;
        }
        composer.setAccessibleHelp(null);
        ProviderAccount account = selectedAccount();
        String modelId = selectedModelId();
        if (account == null || modelId == null) {
            addToolRow("Add a provider account and discover a model first.");
            return;
        }
        boolean isNew = current == null;
        clearEmptyState();
        composer.clear();
        addUserCard(text);
        stopStreamFlush();
        streamTextNodes = 0;
        TextFlow answerFlow = addAssistantStreamCard();
        activeBubble = answerFlow;
        activeCard = (VBox) answerFlow.getParent();
        activeUserPrompt = text;
        lastUserPrompt = text;
        activeModelId = modelId;
        activeProviderAccountId = account.getId() == null ? "" : account.getId().toString();
        answerStartedAt = System.currentTimeMillis();

        ChatStreamListener listener = new ChatStreamListener(new UpdateBubble());
        ToolAwareListener aware = new ToolAwareListener(listener);
        boolean toolsSupported = selectedModelSupportsTools();
        activeListener = listener;
        streamFinalized = false;
        cancelRequested.set(false);
        setStreaming(true);
        submitBackground(new SendTask(account, modelId, text, aware, isNew, true,
            toolsSupported, appliedSystemInstruction, ownerWindow()));
    }

    void regenerate(UUID userMessageId, String previousUserText) {
        regenerate(userMessageId, previousUserText, null);
    }

    /** Same branch-preserving regeneration, optionally with a model other than the selection. */
    void regenerate(UUID userMessageId, String previousUserText, String modelOverride) {
        if (previousUserText.length() == 0 || userMessageId == null) {
            addToolRow("Nothing to regenerate here.");
            return;
        }
        if (activeListener != null && !activeListener.isComplete()) {
            Ui.setStatus(statusLine, "Stop the current response before regenerating.");
            return;
        }
        Conversation conversation = current;
        ProviderAccount account = selectedAccount();
        String modelId = modelOverride == null || modelOverride.length() == 0
            ? selectedModelId() : modelOverride;
        boolean toolsSupported = selectedModelSupportsTools();
        if (conversation == null || account == null || modelId == null) {
            addToolRow("Select a conversation, account, and model first.");
            return;
        }
        clearEmptyState();
        composer.clear();
        // Branching keeps the superseded answer intact in the source conversation.
        String title = conversation.getTitle() + " (branch)";
        pendingToolsSupported = toolsSupported;
        submitBackground(new BranchTask(conversation.getId(), userMessageId,
            previousUserText, title, account, modelId));
    }

    void beginRegeneration() {
        ProviderAccount account = pendingAccount;
        String modelId = pendingModelId;
        String text = pendingText;
        pendingAccount = null;
        pendingModelId = null;
        pendingText = null;
        pendingBranchId = null;
        if (account == null || modelId == null || text == null) {
            return;
        }
        TextFlow answerFlow = addAssistantStreamCard();
        stopStreamFlush();
        streamTextNodes = 0;
        activeBubble = answerFlow;
        activeCard = (VBox) answerFlow.getParent();
        activeUserPrompt = text;
        activeUserId = lastUserId;
        activeModelId = modelId;
        activeProviderAccountId = account.getId() == null ? "" : account.getId().toString();
        answerStartedAt = System.currentTimeMillis();
        ChatStreamListener listener = new ChatStreamListener(new UpdateBubble());
        ToolAwareListener aware = new ToolAwareListener(listener);
        activeListener = listener;
        streamFinalized = false;
        cancelRequested.set(false);
        setStreaming(true);
        // The branch already holds the prompt, so no user message is appended here.
        submitBackground(new SendTask(account, modelId, text, aware, false, false,
            pendingToolsSupported, appliedSystemInstruction, ownerWindow()));
    }

    void cancel() {
        boolean wasStreaming = activeListener != null && !streamFinalized;
        InferenceHandle handle = activeHandle;
        if (handle != null && !handle.isDone()) {
            handle.cancel();
        }
        // A cancel can arrive before the provider returns its handle.
        cancelRequested.set(true);
        finalizeStream();
        if (wasStreaming) {
            Ui.setStatus(statusLine, "Stopped. Your draft is still in the composer.");
        }
    }

    private void finalizeStream() {
        ChatStreamListener listener = activeListener;
        if (listener == null || streamFinalized) {
            return;
        }
        streamFinalized = true;
        stopStreamFlush();
        String answer = listener.getText();
        TokenUsage usage = listener.getUsage();
        boolean failed = listener.getError() != null;
        Conversation conversation = current;
        UUID answerConversationId = activeAnswerConversationId;
        activeListener = null;
        activeHandle = null;
        setStreaming(false);
        updateUsageStatus(usage);
        long latency = answerStartedAt > 0
            ? System.currentTimeMillis() - answerStartedAt : 0L;
        answerStartedAt = 0L;
        MessageMetadata meta = new MessageMetadata(activeModelId, System.currentTimeMillis(),
            usage == null ? 0L : usage.getPromptTokens(),
            usage == null ? 0L : usage.getCompletionTokens(),
            usage == null ? 0L : usage.getCachedTokens(), latency,
            MessageMetadata.finishReason(failed, listener.isTruncated(),
                listener.getFinishReason()));
        // Failed answers are not stored, so their metadata must not attach to a later one.
        pendingAssistantMetadata = failed ? null : meta;
        if (failed) {
            statusLine.setAccessibleText("Response failed. See the thread for details.");
            // The error stays visible in the answer bubble instead of becoming Markdown.
            activeCard = null;
            activeBubble = null;
            activeUserPrompt = "";
            activeUserId = null;
        } else {
            renderFinalAnswer(answer);
        }
        submitBackground(new PersistAnswer(conversation, answer, usage, failed,
            answerConversationId, pendingAssistantMetadata));
    }

    void renderThread() {
        windowStart = windowStartFor(threadMessages.size(), threadMessages.size(),
            RENDER_WINDOW_SIZE);
        adjustingScroll = true;
        renderingWindow = true;
        try {
            renderWindow();
            refreshThreadSearch();
        } finally {
            renderingWindow = false;
            adjustingScroll = false;
        }
        messageScroll.setVvalue(1.0);
    }

    /** Renders the messages in [windowStart, windowStart + RENDER_WINDOW_SIZE). */
    void renderWindow() {
        messages.getChildren().clear();
        messageCards.clear();
        searchMatchNodes.clear();
        searchMatchIndex = 0;
        rovingCardIndex = 0;
        if (threadMessages.size() == 0) {
            showEmptyState();
            return;
        }
        int end = Math.min(threadMessages.size(), windowStart + RENDER_WINDOW_SIZE);
        if (windowStart > 0) {
            addEarlierMessagesRow();
        } else if (hasEarlierMessages) {
            addLoadEarlierRow();
        }
        String previousUserText = "";
        UUID previousUserId = null;
        int previousIndex = previousUserIndex(threadMessages, windowStart);
        if (previousIndex >= 0) {
            ChatMessage previous = threadMessages.get(previousIndex);
            previousUserText = stripAttachmentMarkers(previous.getText());
            previousUserId = previous.getId();
        }
        for (int index = windowStart; index < end; index++) {
            ChatMessage message = threadMessages.get(index);
            String role = message.getRole();
            if ("tool".equals(role)) {
                if (!addTypedToolMessage(message, previousUserText, previousUserId)) {
                    addToolRow(message.getText());
                }
            } else if ("assistant".equals(role)) {
                if (!addTypedToolMessage(message, previousUserText, previousUserId)) {
                    addAssistantMarkdownCard(message.getText(), previousUserText,
                        previousUserId, message);
                }
            } else {
                String text = message.getText();
                addUserCard(text, message);
                previousUserText = stripAttachmentMarkers(text);
                previousUserId = message.getId();
            }
        }
        refreshLastUserFromThread();
        applyRovingTabIndex();
    }

    private RequestMessage requestMessage(String formatted, List<ChatMessage> history) {
        int separator = formatted.indexOf(':');
        String roleText = separator < 0 ? "user" : formatted.substring(0, separator);
        String role = "assistant".equals(roleText) || "tool".equals(roleText)
            ? roleText : "user";
        String content = separator < 0 ? formatted : formatted.substring(separator + 2);
        RequestMessage request = new RequestMessage(role, content);
        ChatMessage stored = null;
        for (int index = history.size() - 1; index >= 0; index--) {
            ChatMessage candidate = history.get(index);
            if (role.equals(candidate.getRole()) && content.equals(candidate.getText())) {
                stored = candidate;
                break;
            }
        }
        if (stored == null) {
            return request;
        }
        try {
            RequestMessage typed = ToolMessageContent.toRequestMessage(stored);
            MessageParts.applyToRequest(typed, stored);
            return typed;
        } catch (java.io.IOException error) {
            // Preserve the readable text if a future content version is not understood here.
        }
        return request;
    }

    /** Surfaces the denial reason once the approval prompt expires. */
    class ChatApprovalNotice implements ChatApprovalHandler.TimeoutNotice {
        public void approvalTimedOut() {
            Platform.runLater(new ApprovalTimedOut());
        }
    }

    class ApprovalTimedOut implements Runnable {
        public void run() {
            addToolRow(ChatApprovalHandler.TIMEOUT_MESSAGE);
            Ui.setStatusError(statusLine, ChatApprovalHandler.TIMEOUT_MESSAGE);
        }
    }

    private class UpdateBubble implements Runnable {
        public void run() {
            ChatStreamListener listener = activeListener;
            if (listener == null || activeBubble == null) {
                return;
            }
            // At most one flush is scheduled; deltas accumulate in the listener.
            if (streamFlushPending) {
                return;
            }
            streamFlushPending = true;
            streamFlush.playFromStart();
        }
    }

    class StreamFlushHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            streamFlushPending = false;
            flushStream();
        }
    }

    void stopStreamFlush() {
        streamFlush.stop();
        streamFlushPending = false;
    }

    /** Paints the accumulated delta at a throttled rate and merges old Text nodes. */
    void flushStream() {
        ChatStreamListener listener = activeListener;
        Node bubble = activeBubble;
        if (listener == null || !(bubble instanceof TextFlow)) {
            return;
        }
        TextFlow flow = (TextFlow) bubble;
        listener.consumeUpdateFlag();
        if (listener.getError() != null) {
            flow.getChildren().setAll(new Text("Error: " + listener.getError()));
            state.getDiagnostics().recordError(listener.getError());
        } else {
            String delta = listener.consumeNewText();
            if (delta.length() > 0) {
                flow.getChildren().add(new Text(delta));
                streamTextNodes++;
                if (streamTextNodes >= STREAM_COALESCE_NODES) {
                    coalesceStreamText(flow);
                }
            }
        }
        updateUsageStatus(listener.getUsage());
        messageScroll.setVvalue(1.0);
        if (listener.isComplete()) {
            boolean failed = listener.getError() != null;
            finalizeStream();
            if (failed) {
                Ui.setStatusError(statusLine, "Response failed. See the thread for details.");
            }
        }
    }

    void coalesceStreamText(TextFlow flow) {
        StringBuilder combined = new StringBuilder();
        for (int index = 0; index < flow.getChildren().size(); index++) {
            Node child = flow.getChildren().get(index);
            if (child instanceof Text) {
                combined.append(((Text) child).getText());
            }
        }
        flow.getChildren().setAll(new Text(combined.toString()));
        streamTextNodes = 1;
    }

    private class ToolAwareListener implements StreamListener {
        private final ChatStreamListener delegate;

        ToolAwareListener(ChatStreamListener value) {
            this.delegate = value;
        }

        public void onChunk(InferenceChunk chunk) {
            delegate.onChunk(chunk);
            if (chunk == null) {
                return;
            }
            String detail;
            if (InferenceChunk.TOOL_CALL.equals(chunk.getType())) {
                try {
                    ToolCall call = ToolCallParser.parse(chunk.getToolCallJson());
                    detail = "Model requested " + call.getName();
                } catch (java.io.IOException error) {
                    detail = "A malformed tool request was blocked.";
                }
            } else if (InferenceChunk.TOOL_RESULT.equals(chunk.getType())) {
                detail = chunk.getText();
            } else {
                return;
            }
            Platform.runLater(new AddToolEvent(detail));
        }

        public void onError(Throwable error) {
            delegate.onError(error);
        }

        public void onComplete() {
            delegate.onComplete();
        }
    }

    private class SendTask implements Runnable {
        private final ProviderAccount account;
        private final String modelId;
        private final String text;
        private final ToolAwareListener listener;
        private final boolean isNew;
        private final boolean appendUser;
        private final boolean toolsSupported;
        private final String customInstruction;
        private final Window owner;

        SendTask(ProviderAccount accountValue, String modelValue, String textValue,
                 ToolAwareListener listenerValue, boolean newValue, boolean appendUserValue,
                 boolean toolsSupportedValue, String customInstructionValue,
                 Window ownerValue) {
            this.account = accountValue;
            this.modelId = modelValue;
            this.text = textValue;
            this.listener = listenerValue;
            this.isNew = newValue;
            this.appendUser = appendUserValue;
            this.toolsSupported = toolsSupportedValue;
            this.customInstruction = customInstructionValue == null
                ? "" : customInstructionValue;
            this.owner = ownerValue;
        }

        public void run() {
            try {
                String resolvedModel = state.getProviders().resolveModel(account, modelId);
                Conversation conversation = prepareConversation();
                InferenceRequest request = new InferenceRequest();
                request.setAccount(account);
                request.setModelId(resolvedModel);
                request.setBaseUrl(account.getEndpoint());
                request.setStreaming(true);
                request.setMaxTokens(4096);
                request.setCachePrefix(true);
                String systemInstruction = BASE_SYSTEM_INSTRUCTION;
                if (this.customInstruction.length() > 0) {
                    systemInstruction = BASE_SYSTEM_INSTRUCTION + "\n\n"
                        + this.customInstruction;
                }
                request.setSystemInstruction(systemInstruction);
                List<ChatMessage> history = state.getConversations()
                    .messages(conversation.getId(), PAGE_SIZE, Long.MAX_VALUE);
                ContextBuilder builder = new ContextBuilder(state.getTokenizers(), modelId);
                String summary = summarize(builder, history);
                List<RetrievedItem> retrieved = retrieveContext(text, history);
                ToolSetup toolSetup = toolSetup();
                ContextSnapshot context = applyContext(request, builder, history,
                    systemInstruction, summary, retrieved, toolSetup, resolvedModel);
                publishContextReport(context, builder, systemInstruction, summary, retrieved,
                    history, toolSetup.toolsJson, text);
                ChatToolRunner runner = new ChatToolRunner();
                ChatApprovalHandler approvals = new ChatApprovalHandler(state, cancelRequested);
                approvals.setNotice(new ChatApprovalNotice());
                approvals.setOwner(this.owner);
                final UUID conversationId = conversation.getId();
                ChatToolRunner.ToolEventSink historySink = new ChatToolRunner.ToolEventSink() {
                    public void onToolCalls(List<ToolCall> calls, String assistantText)
                            throws java.io.IOException {
                        state.getConversations()
                            .appendToolCalls(conversationId, calls, assistantText);
                    }

                    public void onToolResult(ToolCall call, String content, boolean error)
                            throws java.io.IOException {
                        state.getConversations()
                            .appendToolResult(conversationId, call, content, error);
                    }
                };
                runner.run(request, toolSetup.adapter, toolSetup.tools, state.getPermissions(),
                    approvals, toolSetup.workspace, listener, new ActiveHandleListener(),
                    cancelRequested, historySink);
            } catch (Exception error) {
                listener.onError(error);
                listener.onComplete();
            }
        }

        private Conversation prepareConversation() {
            Conversation conversation = current;
            if (isNew || conversation == null) {
                String title = text.length() > 56 ? text.substring(0, 56) : text;
                conversation = state.getConversations().create(title, "chat");
                current = conversation;
                Platform.runLater(new ConversationCreated(conversation));
            }
            activeAnswerConversationId = conversation.getId();
            if (appendUser) {
                // Persist the prompt before inference so a restart keeps it.
                ChatMessage userMessage = state.getConversations()
                    .append(conversation.getId(), "user", text);
                activeUserId = userMessage.getId();
                Platform.runLater(new TrackLastUser(userMessage.getId()));
                Platform.runLater(new AppendThreadMessage(userMessage, conversation.getId()));
                linkPendingAttachments(userMessage, text);
            }
            return conversation;
        }

        private String summarize(ContextBuilder builder, List<ChatMessage> history) {
            if (history.size() <= 12) {
                return "";
            }
            IncrementalSummarizer summarizer =
                new IncrementalSummarizer(builder.adapter(), 256);
            return summarizer.summaryFor(history, 256);
        }

        private List<RetrievedItem> retrieveContext(String query, List<ChatMessage> history) {
            ContextRetriever retriever = new ContextRetriever(
                new ContextRetriever.SearchServiceSource(state.getSearch()));
            return retriever.retrieve(query, history);
        }

        private ToolSetup toolSetup() throws java.io.IOException {
            ToolSetup setup = new ToolSetup();
            setup.toolsJson = "";
            setup.adapter = state.getProviders().adapter(account);
            setup.tools = null;
            setup.workspace = state.getWorkspace().toRealPath().toString();
            if (toolsSupported) {
                setup.tools = state.toolsFor(setup.workspace);
                setup.toolsJson = ChatToolRunner.toolSchemas(setup.tools, setup.adapter);
            }
            return setup;
        }

        private ContextSnapshot applyContext(InferenceRequest request, ContextBuilder builder,
                List<ChatMessage> history, String systemInstruction, String summary,
                List<RetrievedItem> retrieved, ToolSetup toolSetup, String resolvedModel) {
            ContextRequest contextRequest = new ContextRequest();
            contextRequest.setSystemInstruction(systemInstruction);
            contextRequest.setWorkspaceInstruction("");
            contextRequest.setToolsJson(toolSetup.toolsJson);
            contextRequest.setSummary(summary);
            contextRequest.setRetrieved(retrieved);
            contextRequest.setHistory(history);
            contextRequest.setMaxContextTokens(32000);
            ContextSnapshot context = builder.build(contextRequest);
            CacheKeyPlan keyPlan = CacheKeyPlan.derive(previousCacheKeyPlan,
                account.getProviderId(), resolvedModel, systemInstruction,
                toolSetup.toolsJson, toolSetup.workspace);
            previousCacheKeyPlan = keyPlan;
            state.getCacheMetrics().recordKeyPlan(keyPlan);
            request.setSystemInstruction(context.getPrefix());
            if (toolSetup.toolsJson.length() > 0) {
                request.setToolsJson(toolSetup.toolsJson);
            }
            for (int index = 0; index < context.getMessages().size(); index++) {
                request.getMessages().add(
                    requestMessage(context.getMessages().get(index), history));
            }
            return context;
        }

        private void publishContextReport(ContextSnapshot context, ContextBuilder builder,
                String systemInstruction, String summary, List<RetrievedItem> retrieved,
                List<ChatMessage> history, String toolsJson, String text) {
            ContextReport report = contextReport(context, builder.adapter(),
                systemInstruction, "", toolsJson, summary, retrieved, history, text);
            lastContextReport = report;
            Platform.runLater(new UpdateContextReport(report));
        }
    }

    public void newConversation() {
        new NewConversationHandler().handle(null);
    }

    private class NewConversationHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            current = null;
            chatTitle.setText("New conversation");
            showEmptyState();
            searchField.clear();
            lastUserId = null;
            lastUserPrompt = "";
            threadMessages.clear();
            threadConversationId = null;
            oldestLoadedSequence = 0L;
            hasEarlierMessages = false;
            Ui.setStatus(statusLine, "");
            updateHeader();
        }
    }

    private class SendHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            send();
        }
    }

    private class CancelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            cancel();
        }
    }

    private class MoreMenuOpening implements EventHandler<Event> {
        public void handle(Event event) {
            refreshMoreMenu();
        }
    }


    MessageMetadata metadataFor(ChatMessage message) {
        if (message == null) {
            // why: no message means there is no metadata row to show.
            return null;
        }
        MessageMetadata known = messageMetadata.get(message.getId());
        if (known != null) {
            return known;
        }
        // Reloaded rows carry their metadata from the database, not the session cache.
        return new MessageMetadata(message.getModelId(), message.getCreatedAt(),
            message.getPromptTokens(), message.getCompletionTokens(),
            message.getCachedTokens(), message.getLatencyMillis(), message.getFinishReason());
    }

    class PersistAnswer implements Runnable {
        final Conversation conversation;
        final String answer;
        final TokenUsage usage;
        final boolean failed;
        final UUID answerConversationId;
        final MessageMetadata metadata;
        final String providerAccountId;

        PersistAnswer(Conversation conversationValue, String answerValue,
                      TokenUsage usageValue, boolean failedValue, UUID answerIdValue,
                      MessageMetadata metadataValue) {
            this.conversation = conversationValue;
            this.answer = answerValue;
            this.usage = usageValue;
            this.failed = failedValue;
            this.answerConversationId = answerIdValue;
            this.metadata = metadataValue;
            this.providerAccountId = activeProviderAccountId;
        }

        public void run() {
            try {
                ChatMessage stored = null;
                if (!failed && conversation != null && answer.length() > 0) {
                    stored = new ChatMessage();
                    stored.setConversationId(conversation.getId());
                    stored.setRole("assistant");
                    stored.setText(answer);
                    this.applyMetadata(stored);
                    new ConversationRepository(state.getDatabase()).appendMessage(stored);
                }
                if (usage != null) {
                    state.getCacheMetrics().record(usage);
                }
                if (stored != null) {
                    // The bubble is already on screen; only the window bookkeeping changes.
                    Platform.runLater(new AppendThreadMessage(stored, conversation.getId()));
                    Platform.runLater(new MarkUnread(this.answerConversationId));
                } else {
                    Platform.runLater(new ClearPendingMetadata());
                }
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save response: "
                    + error.getMessage()));
            }
        }

        void applyMetadata(ChatMessage message) {
            if (this.metadata == null) {
                return;
            }
            message.setModelId(this.metadata.getModel());
            message.setProviderAccountId(this.providerAccountId);
            message.setPromptTokens(this.metadata.getPromptTokens());
            message.setCompletionTokens(this.metadata.getCompletionTokens());
            message.setCachedTokens(this.metadata.getCachedTokens());
            message.setLatencyMillis(this.metadata.getLatencyMillis());
            message.setFinishReason(this.metadata.getFinishReason());
        }
    }
}
