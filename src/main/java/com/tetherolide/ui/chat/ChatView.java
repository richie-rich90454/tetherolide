package com.tetherolide.ui.chat;

import com.tetherolide.app.AppState;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextRetriever;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.context.IncrementalSummarizer;
import com.tetherolide.context.RetrievedItem;
import com.tetherolide.conversation.advanced.ConversationExporter;
import com.tetherolide.conversation.advanced.ConversationFlags;
import com.tetherolide.conversation.ChatToolRunner;
import com.tetherolide.conversation.ToolMessageContent;
import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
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
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.markdown.MarkdownRenderer;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.tool.ToolRegistry;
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
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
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
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.FileChooser;
import javafx.util.Callback;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** A responsive chat environment with a conversation sidebar and coalesced streaming. */
public class ChatView {

    private static final int PAGE_SIZE = 100;
    private static final int NARROW_WIDTH = 820;
    private static final double SIDEBAR_WIDTH = 270;
    private static final double THREAD_WIDTH = 900;
    private static final double COMPOSER_WIDTH = 960;

    private final AppState state;
    private final ConversationExporter exporter;
    private final ConversationFlags flags;
    private final ObservableList<String> titles = FXCollections.observableArrayList();
    private final ArrayList<Conversation> cachedConversations = new ArrayList<Conversation>();
    private final ArrayList<String> lowerTitles = new ArrayList<String>();
    private final ArrayList<UUID> conversationIds = new ArrayList<UUID>();
    private final HashMap<UUID, Conversation> conversationById = new HashMap<UUID, Conversation>();
    private final HashMap<UUID, Integer> conversationIndexById = new HashMap<UUID, Integer>();
    private final ArrayList<ChatMessage> threadMessages = new ArrayList<ChatMessage>();
    private UUID threadConversationId;
    private long oldestLoadedSequence;
    private boolean hasEarlierMessages;
    private final ListView<String> conversationList = new ListView<String>(titles);
    private final TextField searchField = new TextField();
    private final VBox messages = new VBox(18);
    private final ScrollPane messageScroll = new ScrollPane();
    private final TextArea composer = new TextArea();
    private final ComboBox<String> accountBox = new ComboBox<String>();
    private final ComboBox<String> modelBox = new ComboBox<String>();
    private final ComboBox<String> presetBox = new ComboBox<String>();
    private final CheckBox workspaceTools = new CheckBox("Tools");
    private final ArrayList<ProviderAccount> accountList = new ArrayList<ProviderAccount>();
    private final ArrayList<ModelDescriptor> modelList = new ArrayList<ModelDescriptor>();
    private final ArrayList<PromptPreset> presetList = new ArrayList<PromptPreset>();
    private final ArrayList<String> pendingAttachmentNames = new ArrayList<String>();
    private final ArrayList<UUID> pendingAttachmentIds = new ArrayList<UUID>();
    private final Label chatTitle = new Label("New conversation");
    private final Label accountChip = Ui.chip("No account");
    private final Label modelChip = Ui.chip("No model");
    private final Label usageLabel = new Label("Tokens: 0");
    private final Label statusLine = Ui.status("");
    private final Button savePresetButton = new Button("Save preset");
    private final Label streamingLabel = new Label("Thinking...");
    private final Button conversationsButton = new Button("Conversations");
    private final Button stopButton = new Button("Stop", AppIcons.create("stop"));
    private final Button sendButton = new Button("Send", AppIcons.create("send"));
    private final MenuButton moreButton = new MenuButton("More");
    private final MenuItem regenerateItem = new MenuItem("Regenerate last answer");
    private final MenuItem pinItem = new MenuItem("Pin / unpin conversation");
    private final MenuItem archiveItem = new MenuItem("Archive conversation");
    private final MenuItem exportItem = new MenuItem("Export conversation (JSON)");
    private final MenuItem importItem = new MenuItem("Import conversation (JSON)");
    private SplitPane rootPane;
    private VBox sidebarPane;
    private boolean sidebarVisible = true;
    private boolean dividerInitialized = false;
    private double savedDivider = 0.24;
    private volatile Conversation current;
    private volatile InferenceHandle activeHandle;
    private volatile Node activeBubble;
    private volatile VBox activeCard;
    private volatile ChatStreamListener activeListener;
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private boolean streamFinalized = true;
    private boolean updatingPresets;
    private String activeUserPrompt = "";
    private volatile UUID activeUserId;
    private UUID lastUserId;
    private String lastUserPrompt = "";
    private String lastUsageText = "";
    private volatile boolean pendingRegenerate;
    private volatile UUID pendingBranchId;
    private volatile ProviderAccount pendingAccount;
    private volatile String pendingModelId;
    private volatile String pendingText;
    private volatile boolean pendingToolsSupported;

    public ChatView(AppState stateValue) {
        this.state = stateValue;
        this.exporter = state.getConversationExporter();
        this.flags = state.getConversationFlags();
        chatTitle.getStyleClass().add("chat-title");
        usageLabel.getStyleClass().add("usage-label");
        statusLine.getStyleClass().add("composer-status");
        searchField.getStyleClass().add("search-field");
        searchField.setPromptText("Search conversations");
        searchField.textProperty().addListener(new SearchTextListener());
        conversationList.getStyleClass().add("conversation-list");
        conversationList.setCellFactory(new ConversationCellFactory());
        conversationList.getSelectionModel().selectedIndexProperty()
            .addListener(new ConversationSelectionListener());
        composer.getStyleClass().add("composer-input");
        composer.setWrapText(true);
        composer.setPromptText("Message Tetherolide. Ctrl+Enter sends; Escape stops.");
        composer.setPrefRowCount(3);
        composer.setOnKeyPressed(new ComposerKeyHandler());
        accountBox.getSelectionModel().selectedIndexProperty()
            .addListener(new AccountSelectionListener());
        modelBox.getSelectionModel().selectedIndexProperty()
            .addListener(new ModelSelectionListener());
        workspaceTools.setTooltip(new Tooltip(
            "Allow this model to request native workspace tools. Unknown model support must be enabled here."));
        workspaceTools.getStyleClass().add("workspace-tool-toggle");
        workspaceTools.setDisable(true);
        presetBox.setPromptText("Preset");
        presetBox.getSelectionModel().selectedIndexProperty()
            .addListener(new PresetSelectionListener());
        conversationsButton.getStyleClass().add("ghost-button");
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
        moreButton.getStyleClass().add("ghost-button");
        moreButton.setTooltip(new Tooltip("Conversation actions"));
        moreButton.setOnShowing(new MoreMenuOpening());
        moreButton.getItems().add(regenerateItem);
        moreButton.getItems().add(pinItem);
        moreButton.getItems().add(archiveItem);
        moreButton.getItems().add(exportItem);
        moreButton.getItems().add(importItem);
        regenerateItem.setOnAction(new RegenerateLastHandler());
        pinItem.setOnAction(new PinHandler());
        archiveItem.setOnAction(new ArchiveHandler());
        exportItem.setOnAction(new ExportHandler());
        importItem.setOnAction(new ImportHandler());
        FocusSupport.install(sendButton, "Send message");
        FocusSupport.install(stopButton, "Stop response");
        FocusSupport.install(moreButton, "More conversation actions");
        FocusSupport.install(conversationsButton, "Toggle conversation list");
        streamingLabel.getStyleClass().add("typing-dot");
        streamingLabel.setVisible(false);
        streamingLabel.setManaged(false);
        refreshMoreMenu();
        submitBackground(new InitialLoad());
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
        VBox box = new VBox(10);
        box.setPadding(new Insets(14, 12, 12, 12));
        Label heading = new Label("Conversations");
        heading.getStyleClass().add("section-label");
        Button newChat = new Button("New chat", AppIcons.create("plus"));
        newChat.getStyleClass().add("primary-button");
        newChat.setOnAction(new NewConversationHandler());
        FocusSupport.install(newChat, "New chat");
        box.getChildren().add(heading);
        box.getChildren().add(searchField);
        box.getChildren().add(newChat);
        box.getChildren().add(conversationList);
        VBox.setVgrow(conversationList, Priority.ALWAYS);
        return box;
    }

    private Parent buildCenter() {
        messageScroll.getStyleClass().add("thread-scroll");
        messageScroll.setMinWidth(0);
        messageScroll.setFitToWidth(true);
        messages.getStyleClass().add("thread");
        messages.setMaxWidth(THREAD_WIDTH);
        messages.setMinWidth(0);
        messages.setAlignment(Pos.TOP_CENTER);
        // Top-center keeps the thread centered without clipping its beginning while scrolling.
        StackPane centeredThread = new StackPane(messages);
        centeredThread.setAlignment(Pos.TOP_CENTER);
        messageScroll.setContent(centeredThread);

        HBox header = new HBox(10);
        header.getStyleClass().add("chat-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().add(conversationsButton);
        header.getChildren().add(chatTitle);
        header.getChildren().add(Ui.spacer());
        header.getChildren().add(accountChip);
        header.getChildren().add(modelChip);
        header.getChildren().add(moreButton);

        Button attach = new Button("", AppIcons.create("attach"));
        attach.getStyleClass().add("ghost-button");
        attach.setOnAction(new AttachHandler());
        FocusSupport.install(attach, "Attach a file");
        HBox bar = new HBox(8);
        bar.getStyleClass().add("composer-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getChildren().add(accountBox);
        bar.getChildren().add(modelBox);
        bar.getChildren().add(workspaceTools);
        bar.getChildren().add(presetBox);
        savePresetButton.getStyleClass().add("ghost-button");
        savePresetButton.setOnAction(new SavePresetHandler());
        bar.getChildren().add(savePresetButton);
        bar.getChildren().add(attach);
        bar.getChildren().add(Ui.spacer());
        bar.getChildren().add(streamingLabel);
        bar.getChildren().add(usageLabel);
        bar.getChildren().add(stopButton);
        bar.getChildren().add(sendButton);

        VBox composerBox = new VBox(4, composer, statusLine, bar);
        composerBox.getStyleClass().add("composer");
        composerBox.setMaxWidth(COMPOSER_WIDTH);
        composerBox.setMinWidth(0);
        HBox composerWrapper = new HBox(composerBox);
        composerWrapper.setAlignment(Pos.CENTER);

        VBox center = new VBox(header, messageScroll, composerWrapper);
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        showEmptyState();
        return center;
    }

    private void showEmptyState() {
        EmptyState empty = new EmptyState("chat", "Start a conversation",
            "Ask a question, or try one of these suggestions.");
        String[] suggestions = new String[] {
            "Summarize a document",
            "Write a small Java function",
            "Explain a concept simply"
        };
        for (int index = 0; index < suggestions.length; index++) {
            Button chip = new Button(suggestions[index]);
            chip.getStyleClass().add("chip");
            chip.setOnAction(new SuggestionHandler(suggestions[index]));
            empty.getChildren().add(chip);
        }
        messages.getChildren().setAll(empty);
    }

    private void clearEmptyState() {
        if (messages.getChildren().size() == 1
                && messages.getChildren().get(0) instanceof EmptyState) {
            messages.getChildren().clear();
        }
    }

    private Label createMessageCard(String role, String text, String cardStyle,
                                    Pos alignment, double maxWidth) {
        Label body = new Label(text);
        body.getStyleClass().add("message-text");
        body.setWrapText(true);
        body.setMaxWidth(Double.MAX_VALUE);
        Label roleLabel = new Label(role);
        roleLabel.getStyleClass().add("message-role");
        VBox card = new VBox(6, roleLabel, body);
        card.getStyleClass().addAll("card", "message-card", cardStyle);
        card.setMaxWidth(maxWidth);
        HBox row = new HBox(card);
        row.setAlignment(alignment);
        row.setMaxWidth(Double.MAX_VALUE);
        messages.getChildren().add(row);
        return body;
    }

    private Node renderMarkdown(String text) {
        String source = text == null ? "" : text;
        try {
            Parent rendered = MarkdownRenderer.render(source);
            rendered.getStyleClass().add("message-text");
            return rendered;
        } catch (Exception error) {
            // A renderer failure must not blank an otherwise complete answer.
            Label fallback = new Label(source);
            fallback.getStyleClass().add("message-text");
            fallback.setWrapText(true);
            fallback.setMaxWidth(Double.MAX_VALUE);
            return fallback;
        }
    }

    private void attachMessageActions(VBox card, String messageText,
                                      String previousUserText, UUID previousUserId,
                                      boolean assistant) {
        MessageActions menu = new MessageActions(messageText, previousUserText,
            previousUserId, assistant);
        card.setOnContextMenuRequested(new MessageMenuHandler(menu));
    }

    private ArrayList<String> extractAttachmentNames(String text) {
        ArrayList<String> names = new ArrayList<String>();
        if (text == null) {
            return names;
        }
        String marker = "[attached: ";
        int from = 0;
        while (true) {
            int start = text.indexOf(marker, from);
            if (start < 0) {
                break;
            }
            int end = text.indexOf("]", start + marker.length());
            if (end < 0) {
                break;
            }
            names.add(text.substring(start + marker.length(), end).trim());
            from = end + 1;
        }
        return names;
    }

    private String stripAttachmentMarkers(String text) {
        if (text == null) {
            return "";
        }
        String marker = "[attached: ";
        StringBuilder result = new StringBuilder();
        int from = 0;
        while (true) {
            int start = text.indexOf(marker, from);
            if (start < 0) {
                break;
            }
            result.append(text.substring(from, start));
            int end = text.indexOf("]", start + marker.length());
            if (end < 0) {
                break;
            }
            from = end + 1;
        }
        result.append(text.substring(from));
        return result.toString().trim();
    }

    private void addUserCard(String text) {
        Label body = createMessageCard("You", stripAttachmentMarkers(text),
            "message-user", Pos.CENTER_RIGHT, 620);
        VBox card = (VBox) body.getParent();
        ArrayList<String> names = extractAttachmentNames(text);
        if (names.size() > 0) {
            HBox chips = new HBox(6);
            for (int index = 0; index < names.size(); index++) {
                chips.getChildren().add(Ui.chip(names.get(index)));
            }
            card.getChildren().add(chips);
        }
        attachMessageActions(card, text, null, null, false);
        messageScroll.setVvalue(1.0);
    }

    private Label addAssistantCard(String text) {
        Label body = createMessageCard("Tetherolide", text, "message-assistant",
            Pos.CENTER_LEFT, Double.MAX_VALUE);
        messageScroll.setVvalue(1.0);
        return body;
    }

    /**
     * Streaming bubble: deltas are appended as Text nodes, so each update costs the delta
     * instead of copying and re-wrapping the whole accumulated answer.
     */
    private TextFlow addAssistantStreamCard() {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("message-text");
        Label roleLabel = new Label("Tetherolide");
        roleLabel.getStyleClass().add("message-role");
        VBox card = new VBox(6, roleLabel, flow);
        card.getStyleClass().addAll("card", "message-card", "message-assistant");
        card.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(card);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxWidth(Double.MAX_VALUE);
        messages.getChildren().add(row);
        messageScroll.setVvalue(1.0);
        return flow;
    }

    private void addAssistantMarkdownCard(String text, String previousUserText,
                                          UUID previousUserId) {
        Label placeholder = addAssistantCard("");
        VBox card = (VBox) placeholder.getParent();
        int index = card.getChildren().indexOf(placeholder);
        if (index >= 0) {
            card.getChildren().set(index, renderMarkdown(text));
        }
        attachMessageActions(card, text, previousUserText, previousUserId, true);
    }

    private void renderFinalAnswer(String answer) {
        VBox card = activeCard;
        Node bubble = activeBubble;
        if (card != null && bubble != null) {
            int index = card.getChildren().indexOf(bubble);
            String text = answer == null ? "" : answer;
            if (index >= 0 && text.length() > 0) {
                // One replacement after the stream ends; tokens never rebuild the tree.
                card.getChildren().set(index, renderMarkdown(text));
            }
            attachMessageActions(card, text, activeUserPrompt, activeUserId, true);
        }
        activeCard = null;
        activeBubble = null;
        activeUserPrompt = "";
        activeUserId = null;
    }

    private void addPendingAttachment(String name, UUID attachmentId) {
        synchronized (pendingAttachmentIds) {
            pendingAttachmentNames.add(name);
            pendingAttachmentIds.add(attachmentId);
        }
    }

    private void linkPendingAttachments(ChatMessage message) {
        synchronized (pendingAttachmentIds) {
            for (int index = 0; index < pendingAttachmentIds.size(); index++) {
                // The reference text is already in the message; this keeps the file alive.
                state.getAttachments().addReference(message.getId(), pendingAttachmentIds.get(index));
            }
            pendingAttachmentIds.clear();
            pendingAttachmentNames.clear();
        }
    }

    private void addToolRow(String text) {
        Label row = new Label(text);
        row.getStyleClass().addAll("message-tool", "message-text", "label-muted");
        row.setWrapText(true);
        row.setMaxWidth(Double.MAX_VALUE);
        messages.getChildren().add(row);
        messageScroll.setVvalue(1.0);
    }

    private void applyFilter(String query) {
        titles.clear();
        conversationIds.clear();
        conversationIndexById.clear();
        String needle = query == null ? "" : query.trim().toLowerCase();
        for (int index = 0; index < cachedConversations.size(); index++) {
            Conversation conversation = cachedConversations.get(index);
            if (titleMatches(lowerTitles.get(index), needle)) {
                conversationIndexById.put(conversation.getId(), Integer.valueOf(titles.size()));
                titles.add(conversation.getTitle());
                conversationIds.add(conversation.getId());
            }
        }
    }

    /** Rebuilds the id and lowercase-title indexes whenever the conversation cache changes. */
    private void cacheConversations(List<Conversation> conversations) {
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

    static String normalizedTitle(String title) {
        return title == null ? "" : title.toLowerCase();
    }

    static boolean titleMatches(String lowerTitle, String needleLower) {
        return needleLower.length() == 0 || lowerTitle.contains(needleLower);
    }

    static long oldestSequence(List<ChatMessage> loaded) {
        if (loaded == null || loaded.isEmpty()) {
            return 0L;
        }
        return loaded.get(0).getSequence();
    }

    static boolean hasEarlierPage(List<ChatMessage> loaded) {
        return loaded != null && loaded.size() >= PAGE_SIZE;
    }

    private void selectConversation(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return;
        }
        UUID id = conversationIds.get(index);
        Conversation conversation = conversationById.get(id);
        if (conversation != null) {
            current = conversation;
        }
        updateHeader();
        submitBackground(new LoadMessages(id));
    }

    private void updateHeader() {
        if (current == null) {
            chatTitle.setText("New conversation");
        } else {
            chatTitle.setText(current.getTitle());
        }
        int index = accountBox.getSelectionModel().getSelectedIndex();
        if (index >= 0 && index < accountList.size()) {
            accountChip.setText(accountList.get(index).getDisplayName());
        } else {
            accountChip.setText("No account");
        }
        String model = selectedModelId();
        modelChip.setText(model == null ? "No model" : model);
        refreshMoreMenu();
    }

    /** Placeholder rows are prompts, not usable model identifiers. */
    private String selectedModelId() {
        String model = modelBox.getSelectionModel().getSelectedItem();
        if (model == null || model.startsWith("(")) {
            return null;
        }
        return model;
    }

    private boolean selectedModelSupportsTools() {
        int index = modelBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= modelList.size()) {
            return false;
        }
        return !workspaceTools.isDisable() && workspaceTools.isSelected();
    }

    private void updateToolAvailability() {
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

    private void submitBackground(Runnable task) {
        try {
            state.getExecutor().submit(task);
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(statusLine,
                "Background work is at capacity. Try again when the current work finishes.");
        }
    }

    private void refreshMoreMenu() {
        boolean busy = activeListener != null && !activeListener.isComplete();
        boolean hasConversation = current != null;
        boolean canRegenerate = hasConversation && lastUserId != null
            && lastUserPrompt.length() > 0;
        regenerateItem.setDisable(busy || !canRegenerate);
        pinItem.setDisable(!hasConversation);
        archiveItem.setDisable(!hasConversation);
        exportItem.setDisable(!hasConversation);
    }

    private void setStreaming(boolean streaming) {
        sendButton.setDisable(streaming);
        stopButton.setVisible(streaming);
        stopButton.setManaged(streaming);
        streamingLabel.setVisible(streaming);
        streamingLabel.setManaged(streaming);
        refreshMoreMenu();
        if (streaming) {
            Ui.setStatus(statusLine, "Thinking...");
        } else {
            Ui.setStatus(statusLine, lastUsageText);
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

    private ProviderAccount selectedAccount() {
        int index = accountBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accountList.size()) {
            if (accountList.size() > 0) {
                accountBox.getSelectionModel().select(0);
                return accountList.get(0);
            }
            return null;
        }
        return accountList.get(index);
    }

    private void send() {
        String text = composer.getText().trim();
        if (activeListener != null && !activeListener.isComplete()) {
            // The draft stays in the composer; Stop or Escape ends the current response.
            Ui.setStatus(statusLine, "A response is still streaming. Press Stop or Escape first.");
            return;
        }
        if (text.length() == 0) {
            Ui.setStatus(statusLine, "Type a message to send.");
            return;
        }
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
        TextFlow answerFlow = addAssistantStreamCard();
        activeBubble = answerFlow;
        activeCard = (VBox) answerFlow.getParent();
        activeUserPrompt = text;
        lastUserPrompt = text;

        ChatStreamListener listener = new ChatStreamListener(new UpdateBubble());
        ToolAwareListener aware = new ToolAwareListener(listener);
        boolean toolsSupported = selectedModelSupportsTools();
        activeListener = listener;
        streamFinalized = false;
        cancelRequested.set(false);
        setStreaming(true);
        submitBackground(new SendTask(account, modelId, text, aware, isNew, true,
            toolsSupported));
    }

    private void regenerate(UUID userMessageId, String previousUserText) {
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
        String modelId = selectedModelId();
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

    private void beginRegeneration() {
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
        activeBubble = answerFlow;
        activeCard = (VBox) answerFlow.getParent();
        activeUserPrompt = text;
        activeUserId = lastUserId;
        ChatStreamListener listener = new ChatStreamListener(new UpdateBubble());
        ToolAwareListener aware = new ToolAwareListener(listener);
        activeListener = listener;
        streamFinalized = false;
        cancelRequested.set(false);
        setStreaming(true);
        // The branch already holds the prompt, so no user message is appended here.
        submitBackground(new SendTask(account, modelId, text, aware, false, false,
            pendingToolsSupported));
    }

    private void cancel() {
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
        String answer = listener.getText();
        TokenUsage usage = listener.getUsage();
        boolean failed = listener.getError() != null;
        Conversation conversation = current;
        activeListener = null;
        activeHandle = null;
        setStreaming(false);
        updateUsageStatus(usage);
        if (failed) {
            // The error stays visible in the answer bubble instead of becoming Markdown.
            activeCard = null;
            activeBubble = null;
            activeUserPrompt = "";
            activeUserId = null;
        } else {
            renderFinalAnswer(answer);
        }
        submitBackground(new PersistAnswer(conversation, answer, usage, failed));
    }

    private void hideSidebar() {
        if (rootPane.getDividerPositions().length > 0) {
            savedDivider = rootPane.getDividerPositions()[0];
        }
        rootPane.getItems().remove(sidebarPane);
        sidebarVisible = false;
        conversationsButton.setVisible(true);
        conversationsButton.setManaged(true);
    }

    private void showSidebar() {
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

    private class InitialLoad implements Runnable {
        public void run() {
            List<Conversation> conversations = state.getConversations().list(PAGE_SIZE, 0);
            Platform.runLater(new PopulateConversations(conversations));
            List<ProviderAccount> accounts = state.getProviders().listAccounts();
            Platform.runLater(new PopulateAccounts(accounts));
            try {
                List<PromptPreset> presets = state.getPromptPresets().load();
                Platform.runLater(new PopulatePresets(presets));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load presets: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulatePresets implements Runnable {
        private final List<PromptPreset> presets;

        PopulatePresets(List<PromptPreset> value) {
            this.presets = value;
        }

        public void run() {
            updatingPresets = true;
            presetList.clear();
            presetList.addAll(presets);
            ObservableList<String> names = FXCollections.observableArrayList();
            for (int index = 0; index < presetList.size(); index++) {
                names.add(presetList.get(index).getName());
            }
            presetBox.setItems(names);
            presetBox.getSelectionModel().select(-1);
            updatingPresets = false;
        }
    }

    private class SavePresetTask implements Runnable {
        private final PromptPreset preset;

        SavePresetTask(PromptPreset value) {
            this.preset = value;
        }

        public void run() {
            try {
                List<PromptPreset> presets = state.getPromptPresets().load();
                presets.add(preset);
                state.getPromptPresets().save(presets);
                Platform.runLater(new PopulatePresets(presets));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save preset: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulateConversations implements Runnable {
        private final List<Conversation> conversations;

        PopulateConversations(List<Conversation> value) {
            this.conversations = value;
        }

        public void run() {
            cacheConversations(conversations);
            applyFilter(searchField.getText());
        }
    }

    private class PopulateAccounts implements Runnable {
        private final List<ProviderAccount> accounts;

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
                ArrayList<String> empty = new ArrayList<String>();
                empty.add("(add an account in Providers)");
                ObservableList<String> items = FXCollections.observableArrayList(empty);
                modelBox.setItems(items);
                modelBox.getSelectionModel().select(0);
            }
            updateHeader();
        }
    }

    private class LoadModels implements Runnable {
        private final ProviderAccount account;

        LoadModels(ProviderAccount value) {
            this.account = value;
        }

        public void run() {
            List<ModelDescriptor> models = state.getProviders().models(account.getId());
            Platform.runLater(new PopulateModels(models));
        }
    }

    private class PopulateModels implements Runnable {
        private final List<ModelDescriptor> models;

        PopulateModels(List<ModelDescriptor> value) {
            this.models = value;
        }

        public void run() {
            modelList.clear();
            modelList.addAll(models);
            ObservableList<String> ids = FXCollections.observableArrayList();
            for (int index = 0; index < modelList.size(); index++) {
                ids.add(modelList.get(index).getId());
            }
            if (ids.isEmpty()) {
                ids.add("(discover models in Providers)");
            }
            modelBox.setItems(ids);
            modelBox.getSelectionModel().select(0);
            updateHeader();
        }
    }

    private class LoadMessages implements Runnable {
        private final UUID id;

        LoadMessages(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                List<ChatMessage> loaded = state.getConversations()
                    .messages(id, PAGE_SIZE, Long.MAX_VALUE);
                Platform.runLater(new PopulateMessages(loaded, id));
            } catch (Exception error) {
                if (id.equals(pendingBranchId)) {
                    pendingRegenerate = false;
                    pendingBranchId = null;
                    pendingAccount = null;
                    pendingModelId = null;
                    pendingText = null;
                }
                Platform.runLater(new AddToolEvent("Could not load messages: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulateMessages implements Runnable {
        private final List<ChatMessage> loaded;
        private final UUID conversationId;

        PopulateMessages(List<ChatMessage> value, UUID idValue) {
            this.loaded = value;
            this.conversationId = idValue;
        }

        public void run() {
            threadMessages.clear();
            threadMessages.addAll(loaded);
            threadConversationId = conversationId;
            oldestLoadedSequence = oldestSequence(loaded);
            hasEarlierMessages = hasEarlierPage(loaded);
            renderThread();
            if (threadMessages.size() == 0) {
                return;
            }
            if (pendingRegenerate && conversationId.equals(pendingBranchId)) {
                // The branch prefix is on screen; start its replacement answer now.
                pendingRegenerate = false;
                beginRegeneration();
            }
        }
    }

    /** Re-renders the current window of messages; used on load and explicit paging. */
    private void renderThread() {
        messages.getChildren().clear();
        if (threadMessages.size() == 0) {
            showEmptyState();
            return;
        }
        if (hasEarlierMessages) {
            HBox earlierRow = new HBox();
            earlierRow.setAlignment(Pos.CENTER);
            Button earlier = new Button("Load earlier");
            earlier.getStyleClass().add("ghost-button");
            earlier.setOnAction(new LoadEarlierHandler());
            earlierRow.getChildren().add(earlier);
            messages.getChildren().add(earlierRow);
        }
        String previousUserText = "";
        UUID previousUserId = null;
        lastUserId = null;
        for (int index = 0; index < threadMessages.size(); index++) {
            ChatMessage message = threadMessages.get(index);
            String role = message.getRole();
            if ("tool".equals(role)) {
                if (!addTypedToolMessage(message, previousUserText, previousUserId)) {
                    addToolRow(message.getText());
                }
            } else if ("assistant".equals(role)) {
                if (!addTypedToolMessage(message, previousUserText, previousUserId)) {
                    addAssistantMarkdownCard(message.getText(), previousUserText, previousUserId);
                }
            } else {
                String text = message.getText();
                addUserCard(text);
                previousUserText = stripAttachmentMarkers(text);
                previousUserId = message.getId();
                lastUserId = message.getId();
                lastUserPrompt = previousUserText;
            }
        }
        messageScroll.setVvalue(1.0);
    }

    private void loadEarlier() {
        UUID id = threadConversationId;
        long boundary = oldestLoadedSequence;
        if (id == null || boundary <= 1) {
            return;
        }
        submitBackground(new LoadEarlierMessages(id, boundary));
    }

    private class LoadEarlierHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            loadEarlier();
        }
    }

    private class LoadEarlierMessages implements Runnable {
        private final UUID id;
        private final long boundary;

        LoadEarlierMessages(UUID idValue, long boundaryValue) {
            this.id = idValue;
            this.boundary = boundaryValue;
        }

        public void run() {
            try {
                List<ChatMessage> older = state.getConversations()
                    .messages(id, PAGE_SIZE, boundary);
                Platform.runLater(new PrependEarlier(older, id));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load earlier messages: "
                    + error.getMessage()));
            }
        }
    }

    private class PrependEarlier implements Runnable {
        private final List<ChatMessage> older;
        private final UUID id;

        PrependEarlier(List<ChatMessage> value, UUID idValue) {
            this.older = value;
            this.id = idValue;
        }

        public void run() {
            if (id == null || !id.equals(threadConversationId)) {
                return;
            }
            if (older.size() == 0) {
                hasEarlierMessages = false;
                renderThread();
                return;
            }
            threadMessages.addAll(0, older);
            oldestLoadedSequence = oldestSequence(threadMessages);
            hasEarlierMessages = older.size() >= PAGE_SIZE;
            renderThread();
            // Show the newly loaded older block instead of jumping to the bottom.
            messageScroll.setVvalue(0.0);
        }
    }

    private boolean addTypedToolMessage(ChatMessage message, String previousUserText,
                                        UUID previousUserId) {
        try {
            List<ToolMessageContent.Part> parts = ToolMessageContent.parse(message.getContentJson());
            if (parts.isEmpty()) {
                return false;
            }
            for (int index = 0; index < parts.size(); index++) {
                ToolMessageContent.Part part = parts.get(index);
                if ("text".equals(part.getType())) {
                    addAssistantMarkdownCard(part.getContent(), previousUserText, previousUserId);
                    continue;
                }
                VBox card = new VBox(6);
                card.getStyleClass().add("message-tool");
                Label summary = new Label(ToolMessageContent.summary(part));
                summary.getStyleClass().addAll("message-text", "label-muted");
                summary.setWrapText(true);

                String detailName = "tool_call".equals(part.getType())
                    ? "Arguments" : (part.isError() ? "Error result" : "Result");
                String detailText = "tool_call".equals(part.getType())
                    ? part.getArguments() : part.getContent();
                Label detailLabel = new Label(detailName);
                detailLabel.getStyleClass().add("label-muted");
                TextArea detail = new TextArea(detailText);
                detail.setEditable(false);
                detail.setWrapText(true);
                detail.setPrefRowCount(3);
                detail.setMaxHeight(160);
                VBox contents = new VBox(5, detailLabel, detail);
                contents.setVisible(false);
                contents.setManaged(false);

                Button toggle = new Button("Show details");
                toggle.getStyleClass().add("ghost-button");
                toggle.setOnAction(new EventHandler<ActionEvent>() {
                    @Override
                    public void handle(ActionEvent event) {
                        boolean showing = !contents.isVisible();
                        contents.setVisible(showing);
                        contents.setManaged(showing);
                        toggle.setText(showing ? "Hide details" : "Show details");
                    }
                });
                FocusSupport.install(toggle, "Show tool call details");
                card.getChildren().addAll(summary, toggle, contents);
                messages.getChildren().add(card);
            }
            messageScroll.setVvalue(1.0);
            return true;
        } catch (java.io.IOException error) {
            return false;
        }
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
            return ToolMessageContent.toRequestMessage(stored);
        } catch (java.io.IOException error) {
            // Preserve the readable text if a future content version is not understood here.
        }
        return request;
    }

    private class ConversationCreated implements Runnable {
        private final Conversation conversation;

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
            applyFilter(searchField.getText());
            updateHeader();
        }
    }

    private class TrackLastUser implements Runnable {
        private final UUID id;

        TrackLastUser(UUID value) {
            this.id = value;
        }

        public void run() {
            lastUserId = this.id;
            refreshMoreMenu();
        }
    }

    private class UpdateBubble implements Runnable {
        public void run() {
            ChatStreamListener listener = activeListener;
            Node bubble = activeBubble;
            if (listener == null || bubble == null || !listener.consumeUpdateFlag()) {
                return;
            }
            TextFlow flow = (TextFlow) bubble;
            if (listener.getError() != null) {
                flow.getChildren().setAll(new Text("Error: " + listener.getError()));
                state.getDiagnostics().recordError(listener.getError());
            } else {
                String delta = listener.consumeNewText();
                if (delta.length() > 0) {
                    flow.getChildren().add(new Text(delta));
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

    private class AddToolEvent implements Runnable {
        private final String detail;

        AddToolEvent(String value) {
            this.detail = value;
        }

        public void run() {
            addToolRow(detail);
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

        SendTask(ProviderAccount accountValue, String modelValue, String textValue,
                 ToolAwareListener listenerValue, boolean newValue, boolean appendUserValue,
                 boolean toolsSupportedValue) {
            this.account = accountValue;
            this.modelId = modelValue;
            this.text = textValue;
            this.listener = listenerValue;
            this.isNew = newValue;
            this.appendUser = appendUserValue;
            this.toolsSupported = toolsSupportedValue;
        }

        public void run() {
            try {
                String resolvedModel = state.getProviders().resolveModel(account, modelId);
                Conversation conversation = current;
                if (isNew || conversation == null) {
                    String title = text.length() > 56 ? text.substring(0, 56) : text;
                    conversation = state.getConversations().create(title, "chat");
                    current = conversation;
                    Platform.runLater(new ConversationCreated(conversation));
                }
                if (appendUser) {
                    // Persist the prompt before inference so a restart keeps it.
                    ChatMessage userMessage = state.getConversations()
                        .append(conversation.getId(), "user", text);
                    activeUserId = userMessage.getId();
                    Platform.runLater(new TrackLastUser(userMessage.getId()));
                    Platform.runLater(new AppendThreadMessage(userMessage, conversation.getId()));
                    linkPendingAttachments(userMessage);
                }

                InferenceRequest request = new InferenceRequest();
                request.setAccount(account);
                request.setModelId(resolvedModel);
                request.setBaseUrl(account.getEndpoint());
                request.setStreaming(true);
                request.setMaxTokens(4096);
                request.setCachePrefix(true);
                request.setSystemInstruction("You are Tetherolide, a helpful local-first assistant. "
                    + "Use clear Markdown and concise answers.");
                List<ChatMessage> history = state.getConversations()
                    .messages(conversation.getId(), PAGE_SIZE, Long.MAX_VALUE);
                ContextBuilder builder = new ContextBuilder(state.getTokenizers(), modelId);
                String summary = "";
                if (history.size() > 12) {
                    IncrementalSummarizer summarizer =
                        new IncrementalSummarizer(builder.adapter(), 256);
                    summary = summarizer.summaryFor(history, 256);
                }
                ContextRetriever retriever = new ContextRetriever(
                    new ContextRetriever.SearchServiceSource(state.getSearch()));
                List<RetrievedItem> retrieved = retriever.retrieve(text, history);
                ContextSnapshot context = builder.build(request.getSystemInstruction(), "", "",
                    summary, retrieved, history, 32000);
                request.setSystemInstruction(context.getPrefix());
                for (int index = 0; index < context.getMessages().size(); index++) {
                    request.getMessages().add(requestMessage(context.getMessages().get(index), history));
                }
                ProviderAdapter adapter = state.getProviders().adapter(account);
                ToolRegistry tools = null;
                String workspace = state.getWorkspace().toRealPath().toString();
                if (toolsSupported) {
                    tools = state.toolsFor(workspace);
                    request.setToolsJson(ChatToolRunner.toolSchemas(tools, adapter));
                }
                ChatToolRunner runner = new ChatToolRunner();
                ApprovalHandler approvals = new ChatApprovalHandler(state, cancelRequested);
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
                runner.run(request, adapter, tools, state.getPermissions(), approvals,
                    workspace, listener, new ActiveHandleListener(), cancelRequested, historySink);
            } catch (Exception error) {
                listener.onError(error);
                listener.onComplete();
            }
        }
    }

    private class ActiveHandleListener implements ChatToolRunner.HandleListener {
        public void onHandle(InferenceHandle handle) {
            activeHandle = handle;
        }
    }

    private class BranchTask implements Runnable {
        private final UUID conversationId;
        private final UUID userMessageId;
        private final String previousUserText;
        private final String title;
        private final ProviderAccount account;
        private final String modelId;

        BranchTask(UUID conversationValue, UUID userMessageValue, String textValue,
                   String titleValue, ProviderAccount accountValue, String modelValue) {
            this.conversationId = conversationValue;
            this.userMessageId = userMessageValue;
            this.previousUserText = textValue;
            this.title = titleValue;
            this.account = accountValue;
            this.modelId = modelValue;
        }

        public void run() {
            try {
                UUID branchId = state.getConversationBrancher()
                    .branch(conversationId, userMessageId, title);
                List<Conversation> conversations = state.getConversations().list(PAGE_SIZE, 0);
                Platform.runLater(new BranchSucceeded(branchId, conversations,
                    previousUserText, account, modelId));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not branch conversation: "
                    + error.getMessage()));
            }
        }
    }

    private class BranchSucceeded implements Runnable {
        private final UUID branchId;
        private final List<Conversation> conversations;
        private final String text;
        private final ProviderAccount account;
        private final String modelId;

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
            applyFilter("");
            Integer index = conversationIndexById.get(branchId);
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

    private class PersistAnswer implements Runnable {
        private final Conversation conversation;
        private final String answer;
        private final TokenUsage usage;
        private final boolean failed;

        PersistAnswer(Conversation conversationValue, String answerValue,
                      TokenUsage usageValue, boolean failedValue) {
            this.conversation = conversationValue;
            this.answer = answerValue;
            this.usage = usageValue;
            this.failed = failedValue;
        }

        public void run() {
            try {
                ChatMessage stored = null;
                if (!failed && conversation != null && answer.length() > 0) {
                    stored = state.getConversations()
                        .append(conversation.getId(), "assistant", answer);
                }
                if (usage != null) {
                    state.getCacheMetrics().record(usage);
                }
                if (stored != null) {
                    // The bubble is already on screen; only the window bookkeeping changes.
                    Platform.runLater(new AppendThreadMessage(stored, conversation.getId()));
                }
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save response: "
                    + error.getMessage()));
            }
        }
    }

    private class AppendThreadMessage implements Runnable {
        private final ChatMessage message;
        private final UUID conversationId;

        AppendThreadMessage(ChatMessage value, UUID idValue) {
            this.message = value;
            this.conversationId = idValue;
        }

        public void run() {
            if (conversationId.equals(threadConversationId)) {
                threadMessages.add(message);
            }
        }
    }

    private class StoreAttachmentTask implements Runnable {
        private final Path path;

        StoreAttachmentTask(Path value) {
            this.path = value;
        }

        public void run() {
            try {
                String mediaType = Files.probeContentType(path);
                if (mediaType == null) {
                    mediaType = "application/octet-stream";
                }
                Attachment attachment = state.getAttachments()
                    .store(path, path.getFileName().toString(), mediaType);
                Platform.runLater(new AppendAttachment(path.getFileName().toString(),
                    attachment.getId()));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not attach file: " + error.getMessage()));
            }
        }
    }

    private class AppendAttachment implements Runnable {
        private final String fileName;
        private final UUID attachmentId;

        AppendAttachment(String nameValue, UUID idValue) {
            this.fileName = nameValue;
            this.attachmentId = idValue;
        }

        public void run() {
            addPendingAttachment(fileName, attachmentId);
            // The marker travels with the message text, so the model sees it.
            composer.appendText(" [attached: " + fileName + "] ");
            composer.requestFocus();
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

    private class SuggestionHandler implements EventHandler<ActionEvent> {
        private final String suggestion;

        SuggestionHandler(String value) {
            this.suggestion = value;
        }

        public void handle(ActionEvent event) {
            composer.setText(suggestion);
            composer.requestFocus();
            composer.positionCaret(suggestion.length());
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

    private class RegenerateLastHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            regenerate(lastUserId, lastUserPrompt);
        }
    }

    private class AttachHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (rootPane == null || rootPane.getScene() == null) {
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Attach a file");
            File chosen = chooser.showOpenDialog(rootPane.getScene().getWindow());
            if (chosen != null) {
            submitBackground(new StoreAttachmentTask(chosen.toPath()));
            }
        }
    }

    private class ToggleSidebarHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (sidebarVisible) {
                hideSidebar();
            } else {
                showSidebar();
            }
        }
    }

    private class ComposerKeyHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() == KeyCode.ENTER
                    && (event.isControlDown() || event.isMetaDown())) {
                send();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                cancel();
                event.consume();
            }
        }
    }

    private class ConversationSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (newValue != null) {
                selectConversation(newValue.intValue());
            }
        }
    }

    private class SearchTextListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            applyFilter(newValue);
        }
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (newValue == null) {
                return;
            }
            int index = newValue.intValue();
            if (index >= 0 && index < accountList.size()) {
            submitBackground(new LoadModels(accountList.get(index)));
            }
        }
    }

    private class ModelSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            updateToolAvailability();
        }
    }

    private class SidebarWidthListener implements ChangeListener<Number> {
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
            presetBox.setVisible(!compact);
            presetBox.setManaged(!compact);
            savePresetButton.setVisible(!compact);
            savePresetButton.setManaged(!compact);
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

    private void exportConversation() {
        Conversation conversation = current;
        if (conversation == null) {
            addToolRow("No conversation to export.");
            return;
        }
        if (rootPane == null || rootPane.getScene() == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export conversation");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File target = chooser.showSaveDialog(rootPane.getScene().getWindow());
        if (target != null) {
            submitBackground(new ExportTask(conversation.getId(), target.toPath()));
        }
    }

    private void importConversation() {
        if (rootPane == null || rootPane.getScene() == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import conversation");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        File source = chooser.showOpenDialog(rootPane.getScene().getWindow());
        if (source != null) {
            submitBackground(new ImportTask(source.toPath()));
        }
    }

    private class PresetSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (updatingPresets || newValue == null) {
                return;
            }
            int index = newValue.intValue();
            if (index >= 0 && index < presetList.size()) {
                composer.setText(presetList.get(index).getPrompt());
                composer.requestFocus();
            }
        }
    }

    private class SavePresetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String text = composer.getText().trim();
            if (text.length() == 0) {
                addToolRow("Type a prompt before saving a preset.");
                return;
            }
            TextInputDialog dialog = new TextInputDialog();
            ThemeManager.install(dialog, state);
            dialog.setTitle("Save preset");
            dialog.setHeaderText("Name this prompt preset");
            String chosen = dialog.showAndWait().orElse("");
            String name = chosen.trim();
            if (name.length() == 0) {
                return;
            }
            PromptPreset preset = new PromptPreset();
            preset.setName(name);
            preset.setPrompt(text);
            submitBackground(new SavePresetTask(preset));
        }
    }

    private class MessageMenuHandler implements EventHandler<ContextMenuEvent> {
        private final ContextMenu menu;

        MessageMenuHandler(ContextMenu value) {
            this.menu = value;
        }

        public void handle(ContextMenuEvent event) {
            menu.show((Node) event.getSource(), event.getScreenX(), event.getScreenY());
        }
    }

    private class MessageActions extends ContextMenu {
        MessageActions(String messageText, String previousUserText, UUID previousUserId,
                       boolean assistant) {
            MenuItem copy = new MenuItem("Copy");
            copy.setOnAction(new CopyMessageHandler(messageText));
            this.getItems().add(copy);
            if (assistant) {
                MenuItem regenerate = new MenuItem("Regenerate");
                regenerate.setOnAction(new RegenerateHandler(previousUserText, previousUserId));
                this.getItems().add(regenerate);
            }
            MenuItem pin = new MenuItem("Pin / unpin conversation");
            pin.setOnAction(new PinHandler());
            this.getItems().add(pin);
            MenuItem archive = new MenuItem("Archive conversation");
            archive.setOnAction(new ArchiveHandler());
            this.getItems().add(archive);
            MenuItem export = new MenuItem("Export conversation (JSON)");
            export.setOnAction(new ExportHandler());
            this.getItems().add(export);
            MenuItem importItem = new MenuItem("Import conversation (JSON)");
            importItem.setOnAction(new ImportHandler());
            this.getItems().add(importItem);
        }
    }

    private class CopyMessageHandler implements EventHandler<ActionEvent> {
        private final String text;

        CopyMessageHandler(String value) {
            this.text = value == null ? "" : value;
        }

        public void handle(ActionEvent event) {
            ClipboardContent content = new ClipboardContent();
            content.putString(this.text);
            Clipboard.getSystemClipboard().setContent(content);
        }
    }

    private class RegenerateHandler implements EventHandler<ActionEvent> {
        private final String previousUserText;
        private final UUID previousUserId;

        RegenerateHandler(String value, UUID userIdValue) {
            this.previousUserText = value == null ? "" : value;
            this.previousUserId = userIdValue;
        }

        public void handle(ActionEvent event) {
            regenerate(this.previousUserId, this.previousUserText);
        }
    }

    private class PinHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to pin.");
                return;
            }
            boolean next = !conversation.isPinned();
            conversation.setPinned(next);
            submitBackground(new UpdateFlagTask(conversation.getId(), next, true));
            addToolRow(next ? "Conversation pinned." : "Conversation unpinned.");
        }
    }

    private class ArchiveHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to archive.");
                return;
            }
            conversation.setArchived(true);
            submitBackground(new UpdateFlagTask(conversation.getId(), true, false));
            addToolRow("Conversation archived.");
        }
    }

    private class ExportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation();
        }
    }

    private class ImportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            importConversation();
        }
    }

    private class UpdateFlagTask implements Runnable {
        private final UUID conversationId;
        private final boolean value;
        private final boolean pinned;

        UpdateFlagTask(UUID idValue, boolean flagValue, boolean isPinned) {
            this.conversationId = idValue;
            this.value = flagValue;
            this.pinned = isPinned;
        }

        public void run() {
            try {
                if (pinned && value) {
                    flags.pin(conversationId);
                } else if (pinned) {
                    flags.unpin(conversationId);
                } else {
                    flags.archive(conversationId);
                }
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not update conversation: "
                    + error.getMessage()));
            }
        }
    }

    private class ExportTask implements Runnable {
        private final UUID conversationId;
        private final Path target;

        ExportTask(UUID idValue, Path targetValue) {
            this.conversationId = idValue;
            this.target = targetValue;
        }

        public void run() {
            try {
                String json = exporter.export(conversationId);
                Files.write(target, json.getBytes(StandardCharsets.UTF_8));
                Platform.runLater(new AddToolEvent("Conversation exported."));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not export conversation: "
                    + error.getMessage()));
            }
        }
    }

    private class ImportTask implements Runnable {
        private final Path source;

        ImportTask(Path value) {
            this.source = value;
        }

        public void run() {
            try {
                String json = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
                UUID importedId = state.getConversationExporter().importConversation(json);
                List<Conversation> conversations = state.getConversations().list(PAGE_SIZE, 0);
                Platform.runLater(new ImportSucceeded(importedId, conversations));
            } catch (Exception error) {
                Platform.runLater(new ImportFailed(error.getMessage()));
            }
        }
    }

    private class ImportSucceeded implements Runnable {
        private final UUID importedId;
        private final List<Conversation> conversations;

        ImportSucceeded(UUID idValue, List<Conversation> value) {
            this.importedId = idValue;
            this.conversations = value;
        }

        public void run() {
            cacheConversations(conversations);
            searchField.clear();
            applyFilter("");
            Integer index = conversationIndexById.get(importedId);
            if (index != null) {
                // Clearing first makes the selection listener fire even for the same row.
                conversationList.getSelectionModel().clearSelection();
                conversationList.getSelectionModel().select(index.intValue());
            }
            addToolRow("Conversation imported.");
        }
    }

    private class ImportFailed implements Runnable {
        private final String message;

        ImportFailed(String value) {
            this.message = value;
        }

        public void run() {
            addToolRow("Could not import conversation: " + message);
        }
    }

    private class ConversationCellFactory
            implements Callback<ListView<String>, ListCell<String>> {
        public ListCell<String> call(ListView<String> view) {
            return new ConversationCell();
        }
    }

    private class ConversationCell extends ListCell<String> {
        ConversationCell() {
            getStyleClass().add("conversation-row");
        }

        public void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
            } else {
                setText(item);
            }
        }
    }
}
