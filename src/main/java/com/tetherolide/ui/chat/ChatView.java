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

/** A responsive chat environment with a conversation sidebar and coalesced streaming. */
public class ChatView {

    private static final int PAGE_SIZE = 100;
    private static final int SEARCH_DEBOUNCE_MILLIS = 200;
    private static final int MAX_SEARCH_CHARS = 400;
    private static final int NARROW_WIDTH = 820;
    private static final double SIDEBAR_WIDTH = 270;
    private static final double THREAD_WIDTH = 900;
    private static final double COMPOSER_WIDTH = 960;
    private static final int MAX_SYSTEM_INSTRUCTION = 4000;
    private static final int MAX_PREVIEW_DIMENSION = 480;
    private static final long MAX_PREVIEW_BYTES = 8L * 1024L * 1024L;
    private static final int MAX_ATTACHMENT_INDEX = 500;
    private static final long MAX_ATTACHMENT_BYTES = 64L * 1024L * 1024L;
    private static final int PAGE_CARDS = 5;
    private static final String SYSTEM_INSTRUCTION_KEY = "chat.systemInstruction";
    private static final String PROMPT_TEMPLATES_KEY = "chat.promptTemplates";
    private static final String BASE_SYSTEM_INSTRUCTION =
        "You are Tetherolide, a helpful local-first assistant. "
            + "Use clear Markdown and concise answers.";
    private static final String FILTER_ALL = "All";
    private static final String FILTER_PINNED = "Pinned";
    private static final String FILTER_ARCHIVED = "Archived";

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
    private final PauseTransition searchDebounce =
        new PauseTransition(Duration.millis(SEARCH_DEBOUNCE_MILLIS));
    private final ComboBox<String> conversationFilter = new ComboBox<String>();
    private final ComboBox<String> collectionFilter = new ComboBox<String>();
    private final Button loadMoreButton = new Button("Load more");
    private final ArrayList<ConversationCollection> collectionList =
        new ArrayList<ConversationCollection>();
    private UUID activeCollectionId;
    private boolean hasMoreConversations;
    private boolean updatingCollections;
    private int conversationRequestId;
    private final VBox messages = new VBox(18);
    private final ScrollPane messageScroll = new ScrollPane();
    private final TextField threadSearchField = new TextField();
    private final Button previousMatchButton = new Button("Previous");
    private final Button nextMatchButton = new Button("Next");
    private final Label matchCountLabel = new Label("");
    private final ArrayList<Node> messageCards = new ArrayList<Node>();
    private final ArrayList<Node> searchMatchNodes = new ArrayList<Node>();
    private int searchMatchIndex;
    private final HashSet<UUID> unreadConversationIds = new HashSet<UUID>();
    private volatile UUID activeAnswerConversationId;
    private final TextArea composer = new TextArea();
    private final ComboBox<String> accountBox = new ComboBox<String>();
    private final ComboBox<String> modelBox = new ComboBox<String>();
    private final ComboBox<String> presetBox = new ComboBox<String>();
    private final ComboBox<String> templateBox = new ComboBox<String>();
    private final TextField tagFilterField = new TextField();
    private final CheckBox workspaceTools = new CheckBox("Tools");
    private final ArrayList<ProviderAccount> accountList = new ArrayList<ProviderAccount>();
    private final ArrayList<ModelDescriptor> modelList = new ArrayList<ModelDescriptor>();
    private final ArrayList<PromptPreset> presetList = new ArrayList<PromptPreset>();
    private final ArrayList<PromptTemplates.PromptTemplate> templateList =
        new ArrayList<PromptTemplates.PromptTemplate>();
    private final HashMap<UUID, MessageMetadata> messageMetadata =
        new HashMap<UUID, MessageMetadata>();
    private MessageMetadata pendingAssistantMetadata;
    private long answerStartedAt;
    private String activeModelId = "";
    private String activeProviderAccountId = "";
    private final ArrayList<String> pendingAttachmentNames = new ArrayList<String>();
    private final ArrayList<UUID> pendingAttachmentIds = new ArrayList<UUID>();
    private final Label chatTitle = new Label("New conversation");
    private final Label accountChip = Ui.chip("No account");
    private final Label modelChip = Ui.chip("No model");
    private final Label usageLabel = new Label("Tokens: 0");
    private final Label statusLine = Ui.status("");
    private final Button savePresetButton = new Button("Save preset");
    private final Button deletePresetButton = new Button("Delete preset");
    private final Button saveTemplateButton = new Button("Save template");
    private final Button deleteTemplateButton = new Button("Delete template");
    private final Label streamingLabel = new Label("Thinking...");
    private final Button conversationsButton = new Button("Conversations");
    private final Button contextButton = new Button("Context");
    private final Button instructionButton = new Button("Instructions");
    private final Button saveInstructionButton = new Button("Save instruction");
    private final VBox contextPanel = new VBox(4);
    private final VBox instructionPanel = new VBox(6);
    private final TextArea systemInstructionField = new TextArea();
    private final Label instructionStatus = Ui.status("");
    private final HashMap<String, Attachment> imageAttachments = new HashMap<String, Attachment>();
    private final HashMap<UUID, Attachment> attachmentById = new HashMap<UUID, Attachment>();
    private final Button stopButton = new Button("Stop", AppIcons.create("stop"));
    private final Button sendButton = new Button("Send", AppIcons.create("send"));
    private final MenuButton moreButton = new MenuButton("More");
    private final MenuItem regenerateItem = new MenuItem("Regenerate last answer");
    private final MenuItem regenerateWithModelItem = new MenuItem("Regenerate with model...");
    private final MenuItem editTagsItem = new MenuItem("Edit tags...");
    private final MenuItem pinItem = new MenuItem("Pin / unpin conversation");
    private final MenuItem archiveItem = new MenuItem("Archive conversation");
    private final MenuItem newCollectionItem = new MenuItem("New collection");
    private final MenuItem moveToCollectionItem = new MenuItem("Move to collection");
    private final MenuItem deleteCollectionItem = new MenuItem("Delete collection");
    private final MenuItem compareModelsItem = new MenuItem("Compare models");
    private final MenuItem exportItem = new MenuItem("Export conversation (JSON)");
    private final MenuItem exportMarkdownItem = new MenuItem("Export conversation (Markdown)");
    private final MenuItem exportTextItem = new MenuItem("Export conversation (text)");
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
    private String lastPresetName = "";
    private String lastTemplateName = "";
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
    private volatile ContextReport lastContextReport;
    private CacheKeyPlan previousCacheKeyPlan = CacheKeyPlan.empty();
    private String appliedSystemInstruction = "";

    public ChatView(AppState stateValue) {
        this.state = stateValue;
        this.exporter = state.getConversationExporter();
        this.flags = state.getConversationFlags();
        configureSearchAndFilters();
        configureComposer();
        configureTagAndThreadSearch();
        configureButtons();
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
        reloadConversations(0, false);
        submitBackground(new InitialLoad());
    }

    private void configureSearchAndFilters() {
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
        loadMoreButton.getStyleClass().add("ghost-button");
        loadMoreButton.setOnAction(new LoadMoreHandler());
        loadMoreButton.setAccessibleText("Load more conversations");
        loadMoreButton.setVisible(false);
        loadMoreButton.setManaged(false);
        conversationList.getStyleClass().add("conversation-list");
        conversationList.setCellFactory(new ConversationCellFactory());
        conversationList.getSelectionModel().selectedIndexProperty()
            .addListener(new ConversationSelectionListener());
    }

    private void configureComposer() {
        composer.getStyleClass().add("composer-input");
        composer.setWrapText(true);
        composer.setPromptText("Message Tetherolide. Ctrl+Enter sends; Escape stops.");
        composer.setAccessibleText("Message composer");
        composer.setPrefRowCount(3);
        composer.setOnKeyPressed(new ComposerKeyHandler());
        accountBox.getSelectionModel().selectedIndexProperty()
            .addListener(new AccountSelectionListener());
        accountBox.setAccessibleText("Provider account");
        modelBox.getSelectionModel().selectedIndexProperty()
            .addListener(new ModelSelectionListener());
        modelBox.setAccessibleText("Model");
        workspaceTools.setTooltip(new Tooltip(
            "Allow this model to request native workspace tools. Unknown model support must be enabled here."));
        workspaceTools.getStyleClass().add("workspace-tool-toggle");
        workspaceTools.setAccessibleText("Enable workspace tools");
        workspaceTools.setDisable(true);
        presetBox.setPromptText("Preset");
        presetBox.setAccessibleText("Prompt preset");
        presetBox.getSelectionModel().selectedIndexProperty()
            .addListener(new PresetSelectionListener());
        templateBox.setPromptText("Template");
        templateBox.setAccessibleText("Prompt template");
        templateBox.getSelectionModel().selectedIndexProperty()
            .addListener(new TemplateSelectionListener());
    }

    private void configureTagAndThreadSearch() {
        tagFilterField.getStyleClass().add("search-field");
        tagFilterField.setPromptText("Filter by tag");
        tagFilterField.setAccessibleText("Filter conversations by tag");
        tagFilterField.textProperty().addListener(new TagFilterListener());
        threadSearchField.getStyleClass().add("search-field");
        threadSearchField.setPromptText("Search this conversation");
        threadSearchField.setAccessibleText("Search this conversation");
        threadSearchField.textProperty().addListener(new ThreadSearchListener());
        previousMatchButton.getStyleClass().add("ghost-button");
        previousMatchButton.setOnAction(new PreviousMatchHandler());
        FocusSupport.install(previousMatchButton, "Previous search match");
        nextMatchButton.getStyleClass().add("ghost-button");
        nextMatchButton.setOnAction(new NextMatchHandler());
        FocusSupport.install(nextMatchButton, "Next search match");
        matchCountLabel.getStyleClass().add("label-muted");
    }

    private void configureButtons() {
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

    private void configureContextPanels() {
        contextButton.getStyleClass().add("ghost-button");
        contextButton.setOnAction(new ToggleContextHandler());
        FocusSupport.install(contextButton, "Show the last context snapshot");
        instructionButton.getStyleClass().add("ghost-button");
        instructionButton.setOnAction(new ToggleInstructionHandler());
        FocusSupport.install(instructionButton, "Edit the system instruction");
        contextPanel.setPadding(new Insets(10, 14, 10, 14));
        contextPanel.setVisible(false);
        contextPanel.setManaged(false);
        instructionPanel.setPadding(new Insets(10, 14, 10, 14));
        instructionPanel.setVisible(false);
        instructionPanel.setManaged(false);
        systemInstructionField.setWrapText(true);
        systemInstructionField.setPrefRowCount(3);
        systemInstructionField.setMaxHeight(120);
        systemInstructionField.setPromptText(
            "Extra instructions sent with every message in this conversation.");
        saveInstructionButton.getStyleClass().add("subtle-button");
        saveInstructionButton.setOnAction(new SaveInstructionHandler());
        FocusSupport.install(saveInstructionButton, "Save the system instruction");
        HBox instructionActions = new HBox(8, saveInstructionButton, instructionStatus);
        instructionActions.setAlignment(Pos.CENTER_LEFT);
        instructionPanel.getChildren().add(new Label("System instruction"));
        instructionPanel.getChildren().add(systemInstructionField);
        instructionPanel.getChildren().add(instructionActions);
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
        box.getChildren().add(conversationFilter);
        box.getChildren().add(collectionFilter);
        box.getChildren().add(tagFilterField);
        box.getChildren().add(newChat);
        box.getChildren().add(conversationList);
        box.getChildren().add(loadMoreButton);
        VBox.setVgrow(conversationList, Priority.ALWAYS);
        return box;
    }

    private Parent buildCenter() {
        configureThreadScroll();
        HBox threadSearchBar = buildThreadSearchBar();
        HBox header = buildHeader();
        HBox bar = buildComposerBar();
        HBox composerWrapper = buildComposerWrapper(bar);

        VBox center = new VBox(header, threadSearchBar, contextPanel, instructionPanel,
            messageScroll, composerWrapper);
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        showEmptyState();
        return center;
    }

    private void configureThreadScroll() {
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
    }

    private HBox buildThreadSearchBar() {
        HBox threadSearchBar = new HBox(6);
        threadSearchBar.setAlignment(Pos.CENTER_LEFT);
        threadSearchBar.setPadding(new Insets(0, 14, 0, 14));
        threadSearchField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(threadSearchField, Priority.ALWAYS);
        threadSearchBar.getChildren().add(threadSearchField);
        threadSearchBar.getChildren().add(previousMatchButton);
        threadSearchBar.getChildren().add(nextMatchButton);
        threadSearchBar.getChildren().add(matchCountLabel);
        messages.setOnKeyPressed(new ThreadNavigationHandler());
        return threadSearchBar;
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

    private HBox buildComposerBar() {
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
        FocusSupport.install(savePresetButton, "Save prompt preset");
        deletePresetButton.getStyleClass().add("ghost-button");
        deletePresetButton.setOnAction(new DeletePresetHandler());
        FocusSupport.install(deletePresetButton, "Delete prompt preset");
        bar.getChildren().add(savePresetButton);
        bar.getChildren().add(deletePresetButton);
        bar.getChildren().add(templateBox);
        saveTemplateButton.getStyleClass().add("ghost-button");
        saveTemplateButton.setOnAction(new SaveTemplateHandler());
        FocusSupport.install(saveTemplateButton, "Save prompt template");
        deleteTemplateButton.getStyleClass().add("ghost-button");
        deleteTemplateButton.setOnAction(new DeleteTemplateHandler());
        FocusSupport.install(deleteTemplateButton, "Delete prompt template");
        bar.getChildren().add(saveTemplateButton);
        bar.getChildren().add(deleteTemplateButton);
        bar.getChildren().add(attach);
        bar.getChildren().add(Ui.spacer());
        bar.getChildren().add(streamingLabel);
        bar.getChildren().add(usageLabel);
        bar.getChildren().add(stopButton);
        bar.getChildren().add(sendButton);
        return bar;
    }

    private HBox buildComposerWrapper(HBox bar) {
        VBox composerBox = new VBox(4, composer, statusLine, bar);
        composerBox.getStyleClass().add("composer");
        composerBox.setMaxWidth(COMPOSER_WIDTH);
        composerBox.setMinWidth(0);
        composer.setOnDragOver(new ComposerDragOverHandler());
        composer.setOnDragDropped(new ComposerDropHandler());
        composerBox.setOnDragOver(new ComposerDragOverHandler());
        composerBox.setOnDragDropped(new ComposerDropHandler());
        HBox composerWrapper = new HBox(composerBox);
        composerWrapper.setAlignment(Pos.CENTER);
        return composerWrapper;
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
        card.setFocusTraversable(true);
        card.setAccessibleText(role + ": " + (text == null ? "" : text));
        HBox row = new HBox(card);
        row.setAlignment(alignment);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setUserData(text == null ? "" : text);
        messageCards.add(card);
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
                                      boolean assistant, UUID editMessageId, String editText) {
        MessageActions menu = new MessageActions(messageText, previousUserText,
            previousUserId, assistant, editMessageId, editText);
        card.setOnContextMenuRequested(new MessageMenuHandler(menu));
        card.setFocusTraversable(true);
        FocusSupport.track(card);
        // A visible button keeps the same menu reachable from the keyboard.
        Button more = new Button("More");
        more.getStyleClass().add("ghost-button");
        FocusSupport.install(more, "Message actions");
        more.setOnAction(new ShowMessageMenuHandler(menu, more));
        HBox actions = new HBox(more);
        actions.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().add(actions);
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
        addUserCard(text, null);
    }

    private void addUserCard(String text, ChatMessage message) {
        Label body = createMessageCard("You", stripAttachmentMarkers(text),
            "message-user", Pos.CENTER_RIGHT, 620);
        VBox card = (VBox) body.getParent();
        ArrayList<String> names = extractAttachmentNames(text);
        if (names.size() > 0) {
            HBox chips = new HBox(6);
            for (int index = 0; index < names.size(); index++) {
                chips.getChildren().add(attachmentChip(names.get(index)));
            }
            card.getChildren().add(chips);
        }
        if (message != null) {
            appendTypedPartPreviews(card, message);
        }
        UUID messageId = message == null ? null : message.getId();
        attachMessageActions(card, text, null, null, false, messageId,
            stripAttachmentMarkers(text));
        appendMetadataRow(card, metadataFor(message));
        messageScroll.setVvalue(1.0);
        refreshThreadSearchIfActive();
    }

    /** Renders the non-text parts the chat view understands: images, code, documents. */
    private void appendTypedPartPreviews(VBox card, ChatMessage message) {
        List<MessagePart> parts = MessageParts.parseContentJson(message.getContentJson());
        for (int index = 0; index < parts.size(); index++) {
            MessagePart part = parts.get(index);
            if (MessagePart.IMAGE.equals(part.getType())) {
                card.getChildren().add(imagePartNode(part));
            } else if (MessagePart.CODE.equals(part.getType())) {
                String language = part.getLanguage().length() == 0 ? "" : part.getLanguage();
                card.getChildren().add(renderMarkdown(
                    "```" + language + "\n" + part.getText() + "\n```"));
            } else if (MessagePart.DOCUMENT.equals(part.getType())
                    || MessagePart.AUDIO.equals(part.getType())
                    || MessagePart.VIDEO.equals(part.getType())) {
                card.getChildren().add(mediaPartNode(part));
            }
        }
    }

    private Node imagePartNode(MessagePart part) {
        UUID id = null;
        try {
            id = UUID.fromString(part.getAttachmentId());
        } catch (IllegalArgumentException error) {
            id = null;
        }
        Attachment attachment = id == null ? null : attachmentById.get(id);
        if (attachment != null) {
            Button chip = new Button(MessageParts.describe(part));
            chip.getStyleClass().add("chip");
            chip.setOnAction(new InspectAttachmentHandler(attachment));
            FocusSupport.install(chip, "Preview image " + attachment.getFileName());
            return chip;
        }
        return Ui.chip(MessageParts.describe(part));
    }

    /** Non-image media becomes a typed chip; text documents also offer a bounded preview. */
    private Node mediaPartNode(MessagePart part) {
        VBox box = new VBox(4);
        box.getChildren().add(Ui.chip(AttachmentParts.chipText(part)));
        if (!AttachmentParts.hasPreview(part)) {
            return box;
        }
        Label body = Ui.muted(AttachmentParts.previewText(part.getText(),
            AttachmentParts.MAX_PREVIEW_CHARS));
        body.setVisible(false);
        body.setManaged(false);
        Button toggle = new Button("Preview");
        toggle.getStyleClass().add("ghost-button");
        toggle.setOnAction(new AttachmentPreviewHandler(toggle, body));
        FocusSupport.install(toggle, "Preview document text");
        box.getChildren().add(toggle);
        box.getChildren().add(body);
        return box;
    }

    private class AttachmentPreviewHandler implements EventHandler<ActionEvent> {
        private final Button toggle;
        private final Label body;

        AttachmentPreviewHandler(Button toggleValue, Label bodyValue) {
            this.toggle = toggleValue;
            this.body = bodyValue;
        }

        public void handle(ActionEvent event) {
            boolean showing = !this.body.isVisible();
            this.body.setVisible(showing);
            this.body.setManaged(showing);
            this.toggle.setText(showing ? "Hide preview" : "Preview");
        }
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
        card.setFocusTraversable(true);
        card.setAccessibleText("Tetherolide: streaming response");
        HBox row = new HBox(card);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setUserData("");
        messageCards.add(card);
        messages.getChildren().add(row);
        messageScroll.setVvalue(1.0);
        return flow;
    }

    private void addAssistantMarkdownCard(String text, String previousUserText,
                                          UUID previousUserId) {
        addAssistantMarkdownCard(text, previousUserText, previousUserId, null);
    }

    private void addAssistantMarkdownCard(String text, String previousUserText,
                                          UUID previousUserId, ChatMessage stored) {
        Label placeholder = addAssistantCard("");
        VBox card = (VBox) placeholder.getParent();
        int index = card.getChildren().indexOf(placeholder);
        if (index >= 0) {
            card.getChildren().set(index, renderMarkdown(text));
        }
        Node row = card.getParent();
        if (row != null) {
            row.setUserData(text == null ? "" : text);
        }
        card.setAccessibleText("Tetherolide: " + (text == null ? "" : text));
        attachMessageActions(card, text, previousUserText, previousUserId, true, null, null);
        appendMetadataRow(card, metadataFor(stored));
        refreshThreadSearchIfActive();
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
            Node row = card.getParent();
            if (row != null) {
                row.setUserData(text);
            }
            card.setAccessibleText("Tetherolide: " + text);
            attachMessageActions(card, text, activeUserPrompt, activeUserId, true, null, null);
            appendMetadataRow(card, pendingAssistantMetadata);
        }
        activeCard = null;
        activeBubble = null;
        activeUserPrompt = "";
        activeUserId = null;
        refreshThreadSearchIfActive();
    }

    /** Image attachments become keyboard-reachable preview buttons; others stay chips. */
    private Node attachmentChip(String name) {
        Attachment attachment = imageAttachments.get(name);
        if (attachment != null && isImageMediaType(attachment.getMediaType())) {
            Button chip = new Button(name);
            chip.getStyleClass().add("chip");
            chip.setOnAction(new InspectAttachmentHandler(attachment));
            FocusSupport.install(chip, "Preview image " + name);
            return chip;
        }
        return Ui.chip(name);
    }

    static boolean isImageMediaType(String mediaType) {
        return mediaType != null
            && mediaType.toLowerCase(Locale.ROOT).startsWith("image/");
    }

    static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return (bytes / 1024L) + " KB";
        }
        return String.format(Locale.ROOT, "%.1f MB", Double.valueOf(bytes / (1024.0 * 1024.0)));
    }

    /** Collapsible metadata keeps model, usage, latency, and finish reason out of the way. */
    private void appendMetadataRow(VBox card, MessageMetadata meta) {
        if (card == null || meta == null) {
            return;
        }
        String text = meta.format();
        if (text.length() == 0) {
            return;
        }
        Label detail = Ui.muted(text);
        detail.setVisible(false);
        detail.setManaged(false);
        Button toggle = new Button("Details");
        toggle.getStyleClass().add("ghost-button");
        toggle.setOnAction(new MetadataToggleHandler(toggle, detail));
        FocusSupport.install(toggle, "Show message metadata");
        HBox row = new HBox(toggle);
        row.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().add(row);
        card.getChildren().add(detail);
    }

    private MessageMetadata metadataFor(ChatMessage message) {
        if (message == null) {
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

    private class MetadataToggleHandler implements EventHandler<ActionEvent> {
        private final Button toggle;
        private final Label detail;

        MetadataToggleHandler(Button toggleValue, Label detailValue) {
            this.toggle = toggleValue;
            this.detail = detailValue;
        }

        public void handle(ActionEvent event) {
            boolean showing = !this.detail.isVisible();
            this.detail.setVisible(showing);
            this.detail.setManaged(showing);
            this.toggle.setText(showing ? "Hide details" : "Details");
        }
    }

    private void addPendingAttachment(String name, UUID attachmentId) {
        synchronized (pendingAttachmentIds) {
            pendingAttachmentNames.add(name);
            pendingAttachmentIds.add(attachmentId);
        }
    }

    private void linkPendingAttachments(ChatMessage message, String text) {
        synchronized (pendingAttachmentIds) {
            List<UUID> linked = reconcileAttachmentIds(text, pendingAttachmentNames,
                pendingAttachmentIds);
            for (int index = 0; index < linked.size(); index++) {
                // The reference text is already in the message; this keeps the file alive.
                state.getAttachments().addReference(message.getId(), linked.get(index));
            }
            pendingAttachmentIds.clear();
            pendingAttachmentNames.clear();
        }
    }

    /**
     * Matches surviving {@code [attached: name]} markers to pending ids in order, so an
     * edited or deleted marker can never keep a dead attachment referenced.
     */
    static List<UUID> reconcileAttachmentIds(String text, List<String> names, List<UUID> ids) {
        ArrayList<UUID> linked = new ArrayList<UUID>();
        if (text == null || names == null || ids == null) {
            return linked;
        }
        int limit = Math.min(names.size(), ids.size());
        boolean[] used = new boolean[limit];
        String marker = "[attached: ";
        int from = 0;
        while (true) {
            int start = text.indexOf(marker, from);
            if (start < 0) {
                break;
            }
            int end = text.indexOf(']', start + marker.length());
            if (end < 0) {
                break;
            }
            String name = text.substring(start + marker.length(), end).trim();
            from = end + 1;
            for (int index = 0; index < limit; index++) {
                if (!used[index] && name.equals(names.get(index))) {
                    used[index] = true;
                    linked.add(ids.get(index));
                    break;
                }
            }
        }
        return linked;
    }

    private void addToolRow(String text) {
        Label row = new Label(text);
        row.getStyleClass().addAll("message-tool", "message-text", "label-muted");
        row.setWrapText(true);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setUserData(text == null ? "" : text);
        messages.getChildren().add(row);
        messageScroll.setVvalue(1.0);
    }

    private void applyFilter() {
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

    /** Combines the All/Pinned/Archived choice with the title search. */
    static boolean conversationMatchesFilter(Conversation conversation, String filter,
                                             String lowerTitle, String needleLower) {
        if (conversation == null || !titleMatches(lowerTitle, needleLower)) {
            return false;
        }
        if (FILTER_PINNED.equals(filter)) {
            return conversation.isPinned();
        }
        if (FILTER_ARCHIVED.equals(filter)) {
            return conversation.isArchived();
        }
        return true;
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

    /** Keeps the sidebar query within the length the repository reads. */
    static String boundedSearchQuery(String query) {
        if (query == null) {
            return "";
        }
        if (query.length() <= MAX_SEARCH_CHARS) {
            return query;
        }
        return query.substring(0, MAX_SEARCH_CHARS);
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

    /** A full page means another page may exist; an empty or short page ends paging. */
    static boolean isFullPage(List<Conversation> page) {
        return page != null && page.size() >= PAGE_SIZE;
    }

    private void selectConversation(int index) {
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
        sendButton.setDisable(streaming);
        stopButton.setVisible(streaming);
        stopButton.setManaged(streaming);
        streamingLabel.setVisible(streaming);
        streamingLabel.setManaged(streaming);
        refreshMoreMenu();
        if (streaming) {
            streamingLabel.setAccessibleText("Assistant response streaming");
            statusLine.setAccessibleText("Thinking");
            Ui.setStatus(statusLine, "Thinking...");
        } else {
            streamingLabel.setAccessibleText("Assistant response finished");
            statusLine.setAccessibleText("Response complete");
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

    private class ToggleContextHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            boolean show = !contextPanel.isVisible();
            contextPanel.setVisible(show);
            contextPanel.setManaged(show);
            if (show) {
                renderContextPanel();
            }
        }
    }

    private class ToggleInstructionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            boolean show = !instructionPanel.isVisible();
            instructionPanel.setVisible(show);
            instructionPanel.setManaged(show);
            if (show) {
                systemInstructionField.requestFocus();
            }
        }
    }

    private class ConversationFilterListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            reloadConversations(0, false);
        }
    }

    private class CollectionFilterListener implements ChangeListener<Number> {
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

    private class LoadMoreHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            reloadConversations(cachedConversations.size(), true);
        }
    }

    private void renderContextPanel() {
        contextPanel.getChildren().clear();
        Label heading = new Label("Context snapshot");
        heading.getStyleClass().add("section-label");
        contextPanel.getChildren().add(heading);
        ContextReport report = lastContextReport;
        if (report == null) {
            contextPanel.getChildren().add(Ui.muted(
                "The next message will show its context breakdown."));
            return;
        }
        for (int index = 0; index < report.size(); index++) {
            Label row = new Label(report.labelAt(index) + ": ~"
                + report.countAt(index) + " tokens");
            row.getStyleClass().add("list-subtitle");
            contextPanel.getChildren().add(row);
        }
        Label totals = new Label("Prefix: ~" + report.getPrefixTokens()
            + " | Total: ~" + report.getTotalTokens()
            + " | " + report.getMessageCount() + " messages, "
            + report.getDroppedMessages() + " dropped");
        totals.getStyleClass().add("list-subtitle");
        totals.setWrapText(true);
        contextPanel.getChildren().add(totals);
        Label exactness = Ui.muted(report.isExact()
            ? "Counts reported as exact by the provider." : "Counts are tokenizer estimates.");
        contextPanel.getChildren().add(exactness);
    }

    /** Read-only per-component token estimates derived from the last assembled snapshot. */
    static final class ContextReport {

        private final String[] labels;
        private final long[] counts;
        private final long prefixTokens;
        private final long totalTokens;
        private final int droppedMessages;
        private final int messageCount;
        private final boolean exact;

        ContextReport(String[] labelValues, long[] countValues, long prefixValue,
                      long totalValue, int droppedValue, int messageCountValue,
                      boolean exactValue) {
            this.labels = new String[labelValues.length];
            System.arraycopy(labelValues, 0, this.labels, 0, labelValues.length);
            this.counts = new long[countValues.length];
            System.arraycopy(countValues, 0, this.counts, 0, countValues.length);
            this.prefixTokens = prefixValue;
            this.totalTokens = totalValue;
            this.droppedMessages = droppedValue;
            this.messageCount = messageCountValue;
            this.exact = exactValue;
        }

        int size() {
            return this.labels.length;
        }

        String labelAt(int index) {
            return this.labels[index];
        }

        long countAt(int index) {
            return this.counts[index];
        }

        long getPrefixTokens() {
            return this.prefixTokens;
        }

        long getTotalTokens() {
            return this.totalTokens;
        }

        int getDroppedMessages() {
            return this.droppedMessages;
        }

        int getMessageCount() {
            return this.messageCount;
        }

        boolean isExact() {
            return this.exact;
        }
    }

    static ContextReport contextReport(ContextSnapshot snapshot, TokenizerAdapter adapter,
                                       String system, String workspace, String tools,
                                       String summary, List<RetrievedItem> retrieved,
                                       List<ChatMessage> history, String input) {
        String[] labels = new String[] {
            "System", "Workspace", "Tools", "Summary", "Retrieved", "History",
            "Current input"
        };
        long[] counts = new long[labels.length];
        counts[0] = tokenCount(adapter, system);
        counts[1] = tokenCount(adapter, workspace);
        counts[2] = tokenCount(adapter, tools);
        counts[3] = tokenCount(adapter, summary);
        long retrievedTokens = 0L;
        if (retrieved != null) {
            for (int index = 0; index < retrieved.size(); index++) {
                RetrievedItem item = retrieved.get(index);
                if (item != null) {
                    retrievedTokens += tokenCount(adapter, item.getText());
                }
            }
        }
        counts[4] = retrievedTokens;
        long historyTokens = 0L;
        int historyEnd = history == null ? 0 : history.size();
        // The current input is the last stored turn; count it once, under its own row.
        if (historyEnd > 0 && input != null
                && input.equals(history.get(historyEnd - 1).getText())) {
            historyEnd--;
        }
        for (int index = 0; index < historyEnd; index++) {
            ChatMessage message = history.get(index);
            if (message != null) {
                historyTokens += tokenCount(adapter, message.getText());
            }
        }
        counts[5] = historyTokens;
        counts[6] = tokenCount(adapter, input);
        return new ContextReport(labels, counts, snapshot.getPrefixTokens(),
            snapshot.getTotalTokens(), snapshot.getDroppedMessages(),
            snapshot.getMessages().size(), snapshot.isCountsExact());
    }

    private static long tokenCount(TokenizerAdapter adapter, String text) {
        if (adapter == null || text == null || text.length() == 0) {
            return 0L;
        }
        return adapter.count(text).getCount();
    }

    private class UpdateContextReport implements Runnable {
        private final ContextReport report;

        UpdateContextReport(ContextReport value) {
            this.report = value;
        }

        public void run() {
            if (contextPanel.isVisible()) {
                renderContextPanel();
            }
        }
    }

    private class PopulateSystemInstruction implements Runnable {
        private final String value;

        PopulateSystemInstruction(String value) {
            this.value = value == null ? "" : value;
        }

        public void run() {
            appliedSystemInstruction = this.value;
            systemInstructionField.setText(this.value);
        }
    }

    private class SaveInstructionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String problem = systemInstructionProblem(systemInstructionField.getText());
            if (problem != null) {
                Ui.setStatusError(instructionStatus, problem);
                return;
            }
            String value = systemInstructionField.getText() == null
                ? "" : systemInstructionField.getText().trim();
            saveInstructionButton.setDisable(true);
            Ui.setStatus(instructionStatus, "Saving...");
            submitBackground(new SaveSystemInstructionTask(value));
        }
    }

    private class SaveSystemInstructionTask implements Runnable {
        private final String value;

        SaveSystemInstructionTask(String value) {
            this.value = value;
        }

        public void run() {
            try {
                state.getSettings().put(SYSTEM_INSTRUCTION_KEY, this.value);
                Platform.runLater(new SystemInstructionSaved(this.value, null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new SystemInstructionSaved(this.value,
                    message == null ? error.toString() : message));
            }
        }
    }

    private class SystemInstructionSaved implements Runnable {
        private final String value;
        private final String error;

        SystemInstructionSaved(String value, String error) {
            this.value = value;
            this.error = error;
        }

        public void run() {
            saveInstructionButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(instructionStatus,
                    "Could not save instruction: " + this.error);
                return;
            }
            appliedSystemInstruction = this.value;
            Ui.setStatusSuccess(instructionStatus, "Instruction saved.");
        }
    }

    /** Returns a user-facing problem, or null when the instruction is safe to store. */
    static String systemInstructionProblem(String value) {
        String text = value == null ? "" : value.trim();
        if (text.length() > MAX_SYSTEM_INSTRUCTION) {
            return "System instruction must be " + MAX_SYSTEM_INSTRUCTION
                + " characters or fewer.";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (looksLikeSecret(lower)) {
            return "Remove credentials or secrets before saving a system instruction.";
        }
        return null;
    }

    private static boolean looksLikeSecret(String lower) {
        return containsSecretToken(lower, "sk-") || lower.indexOf("api_key") >= 0
            || lower.indexOf("api-key") >= 0 || lower.indexOf("apikey") >= 0
            || lower.indexOf("password=") >= 0 || lower.indexOf("secret=") >= 0
            || lower.indexOf("bearer ") >= 0 || lower.indexOf("-----begin") >= 0;
    }

    private static boolean containsSecretToken(String lower, String token) {
        int index = lower.indexOf(token);
        while (index >= 0) {
            if (index == 0 || !Character.isLetterOrDigit(lower.charAt(index - 1))) {
                return true;
            }
            index = lower.indexOf(token, index + 1);
        }
        return false;
    }

    private class InspectAttachmentHandler implements EventHandler<ActionEvent> {
        private final Attachment attachment;

        InspectAttachmentHandler(Attachment value) {
            this.attachment = value;
        }

        public void handle(ActionEvent event) {
            submitBackground(new InspectAttachmentTask(this.attachment));
        }
    }

    private class InspectAttachmentTask implements Runnable {
        private final Attachment attachment;

        InspectAttachmentTask(Attachment value) {
            this.attachment = value;
        }

        public void run() {
            String name = this.attachment.getFileName();
            if (!isImageMediaType(this.attachment.getMediaType())) {
                Platform.runLater(new PreviewFailed("Not an image attachment."));
                return;
            }
            try {
                Path path = state.getAttachments().open(this.attachment.getId());
                if (path == null || !Files.isRegularFile(path)) {
                    Platform.runLater(new PreviewFailed("The attachment file is missing."));
                    return;
                }
                long size = Files.size(path);
                if (size > MAX_PREVIEW_BYTES) {
                    Platform.runLater(new PreviewFailed(
                        "The image is larger than " + formatBytes(MAX_PREVIEW_BYTES) + "."));
                    return;
                }
                // Requested bounds cap the decoded size; preserveRatio never upscales layout.
                Image image = new Image(path.toUri().toString(),
                    MAX_PREVIEW_DIMENSION, MAX_PREVIEW_DIMENSION, true, true);
                if (image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) {
                    Platform.runLater(new PreviewFailed("The image could not be decoded."));
                    return;
                }
                Platform.runLater(new ShowImagePreview(name, image, size));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new PreviewFailed(
                    message == null ? error.toString() : message));
            }
        }
    }

    private class ShowImagePreview implements Runnable {
        private final String name;
        private final Image image;
        private final long size;

        ShowImagePreview(String name, Image image, long size) {
            this.name = name;
            this.image = image;
            this.size = size;
        }

        public void run() {
            if (rootPane == null || rootPane.getScene() == null) {
                return;
            }
            ImageView view = new ImageView(this.image);
            view.setPreserveRatio(true);
            view.setFitWidth(Math.min(MAX_PREVIEW_DIMENSION, this.image.getWidth()));
            Label info = new Label(this.name + "  |  " + (int) this.image.getWidth() + "x"
                + (int) this.image.getHeight() + "  |  " + formatBytes(this.size));
            info.getStyleClass().add("label-muted");
            VBox content = new VBox(8, view, info);
            Dialog<Void> dialog = new Dialog<Void>();
            ThemeManager.install(dialog, ChatView.this.state);
            dialog.setTitle("Image preview");
            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.show();
        }
    }

    private class PreviewFailed implements Runnable {
        private final String message;

        PreviewFailed(String value) {
            this.message = value;
        }

        public void run() {
            addToolRow("Could not preview image: " + this.message);
        }
    }

    private class CompareModelsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            openModelComparison();
        }
    }

    private void openModelComparison() {
        if (rootPane == null || rootPane.getScene() == null) {
            addToolRow("Open a provider account first to compare models.");
            return;
        }
        Stage stage = new Stage();
        stage.initOwner(rootPane.getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        ModelsView view = new ModelsView(state);
        Scene scene = new Scene(view.root(), 1040, 760);
        ThemeManager.install(scene, state);
        stage.setScene(scene);
        stage.setTitle("Model comparison");
        stage.show();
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
            toolsSupported, appliedSystemInstruction));
    }

    private void regenerate(UUID userMessageId, String previousUserText) {
        regenerate(userMessageId, previousUserText, null);
    }

    /** Same branch-preserving regeneration, optionally with a model other than the selection. */
    private void regenerate(UUID userMessageId, String previousUserText, String modelOverride) {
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
            pendingToolsSupported, appliedSystemInstruction));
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
            List<ConversationCollection> collections = state.getConversations()
                .listCollections(200, 0);
            Platform.runLater(new PopulateCollections(collections));
            List<ProviderAccount> accounts = state.getProviders().listAccounts();
            Platform.runLater(new PopulateAccounts(accounts));
            try {
                String instruction = state.getSettings().get(SYSTEM_INSTRUCTION_KEY, "");
                Platform.runLater(new PopulateSystemInstruction(instruction));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load instruction: "
                    + error.getMessage()));
            }
            try {
                List<Attachment> attachments = state.getAttachments().list();
                Platform.runLater(new PopulateAttachmentIndex(attachments));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load attachments: "
                    + error.getMessage()));
            }
            try {
                List<PromptPreset> presets = state.getPromptPresets().load();
                Platform.runLater(new PopulatePresets(presets));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load presets: "
                    + error.getMessage()));
            }
            try {
                String templatesJson = state.getSettings().get(PROMPT_TEMPLATES_KEY, "");
                Platform.runLater(new PopulateTemplates(
                    PromptTemplates.decode(templatesJson)));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not load templates: "
                    + error.getMessage()));
            }
        }
    }

    /** Caches image metadata by file name so historical markers stay inspectable. */
    private class PopulateAttachmentIndex implements Runnable {
        private final List<Attachment> attachments;

        PopulateAttachmentIndex(List<Attachment> value) {
            this.attachments = value;
        }

        public void run() {
            imageAttachments.clear();
            attachmentById.clear();
            if (this.attachments == null) {
                return;
            }
            for (int index = 0; index < this.attachments.size(); index++) {
                if (imageAttachments.size() >= MAX_ATTACHMENT_INDEX) {
                    break;
                }
                Attachment attachment = this.attachments.get(index);
                attachmentById.put(attachment.getId(), attachment);
                if (!isImageMediaType(attachment.getMediaType())) {
                    continue;
                }
                // Markers carry only a file name, so the first attachment with that name wins.
                if (!imageAttachments.containsKey(attachment.getFileName())) {
                    imageAttachments.put(attachment.getFileName(), attachment);
                }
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
                int existing = -1;
                for (int index = 0; index < presets.size(); index++) {
                    if (presets.get(index).getName().equals(preset.getName())) {
                        existing = index;
                    }
                }
                if (existing >= 0) {
                    // Upsert by name keeps one preset per name instead of growing duplicates.
                    PromptPreset previous = presets.get(existing);
                    preset.setId(previous.getId());
                    preset.setCreatedAt(previous.getCreatedAt());
                    presets.set(existing, preset);
                } else {
                    presets.add(preset);
                }
                state.getPromptPresets().save(presets);
                Platform.runLater(new PopulatePresets(presets));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save preset: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulateTemplates implements Runnable {
        private final List<PromptTemplates.PromptTemplate> templates;

        PopulateTemplates(List<PromptTemplates.PromptTemplate> value) {
            this.templates = value;
        }

        public void run() {
            templateList.clear();
            if (this.templates != null) {
                templateList.addAll(this.templates);
            }
            templateBox.setItems(FXCollections.observableArrayList(
                PromptTemplates.names(templateList)));
            templateBox.getSelectionModel().select(-1);
        }
    }

    private class TemplateSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            int index = newValue == null ? -1 : newValue.intValue();
            if (index < 0 || index >= templateList.size()) {
                return;
            }
            PromptTemplates.PromptTemplate template = templateList.get(index);
            lastTemplateName = template.getName();
            composer.setText(template.getPrompt());
            systemInstructionField.setText(template.getInstruction());
            // Applying takes effect for the next message without a second Save click.
            appliedSystemInstruction = template.getInstruction().trim();
            composer.requestFocus();
            // Clearing lets the same template be chosen again and refill the fields.
            templateBox.getSelectionModel().clearSelection();
        }
    }

    private class SaveTemplateHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String instruction = systemInstructionField.getText() == null
                ? "" : systemInstructionField.getText();
            String prompt = composer.getText().trim();
            TextInputDialog dialog = new TextInputDialog();
            ThemeManager.install(dialog, state);
            dialog.setTitle("Save template");
            dialog.setHeaderText("Name this instruction + prompt template");
            String name = dialog.showAndWait().orElse("").trim();
            String problem = PromptTemplates.problem(name, instruction, prompt);
            if (problem != null) {
                addToolRow(problem);
                return;
            }
            submitBackground(new SaveTemplateTask(
                new PromptTemplates.PromptTemplate(name, instruction, prompt)));
        }
    }

    private class SaveTemplateTask implements Runnable {
        private final PromptTemplates.PromptTemplate template;

        SaveTemplateTask(PromptTemplates.PromptTemplate value) {
            this.template = value;
        }

        public void run() {
            try {
                ArrayList<PromptTemplates.PromptTemplate> existing =
                    PromptTemplates.decode(state.getSettings()
                        .get(PROMPT_TEMPLATES_KEY, ""));
                ArrayList<PromptTemplates.PromptTemplate> updated =
                    PromptTemplates.upsert(existing, this.template);
                state.getSettings().put(PROMPT_TEMPLATES_KEY,
                    PromptTemplates.encode(updated));
                Platform.runLater(new PopulateTemplates(updated));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save template: "
                    + error.getMessage()));
            }
        }
    }

    private class DeleteTemplateHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = templateBox.getSelectionModel().getSelectedIndex();
            String name = lastTemplateName;
            if (index >= 0 && index < templateList.size()) {
                name = templateList.get(index).getName();
            }
            if (name.length() == 0) {
                addToolRow("Select a template to delete.");
                return;
            }
            submitBackground(new DeleteTemplateTask(name));
        }
    }

    private class DeleteTemplateTask implements Runnable {
        private final String name;

        DeleteTemplateTask(String value) {
            this.name = value;
        }

        public void run() {
            try {
                ArrayList<PromptTemplates.PromptTemplate> existing =
                    PromptTemplates.decode(state.getSettings()
                        .get(PROMPT_TEMPLATES_KEY, ""));
                ArrayList<PromptTemplates.PromptTemplate> updated =
                    PromptTemplates.remove(existing, this.name);
                state.getSettings().put(PROMPT_TEMPLATES_KEY,
                    PromptTemplates.encode(updated));
                Platform.runLater(new PopulateTemplates(updated));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not delete template: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulateConversations implements Runnable {
        private final List<Conversation> conversations;
        private final boolean append;
        private final int requestId;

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
    private void reloadConversations(int offset, boolean append) {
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

    private class LoadConversations implements Runnable {
        private final int offset;
        private final boolean append;
        private final String query;
        private final Boolean pinned;
        private final Boolean archived;
        private final UUID collectionId;
        private final int requestId;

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
                Platform.runLater(new AddToolEvent("Could not load conversations: "
                    + error.getMessage()));
            }
        }
    }

    private class PopulateCollections implements Runnable {
        private final List<ConversationCollection> collections;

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
        messageCards.clear();
        searchMatchNodes.clear();
        searchMatchIndex = 0;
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
                    addAssistantMarkdownCard(message.getText(), previousUserText,
                        previousUserId, message);
                }
            } else {
                String text = message.getText();
                addUserCard(text, message);
                previousUserText = stripAttachmentMarkers(text);
                previousUserId = message.getId();
                lastUserId = message.getId();
                lastUserPrompt = previousUserText;
            }
        }
        messageScroll.setVvalue(1.0);
        refreshThreadSearch();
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
                    addAssistantMarkdownCard(part.getContent(), previousUserText,
                        previousUserId, message);
                    continue;
                }
                VBox card = new VBox(6);
                card.getStyleClass().add("message-tool");
                card.setFocusTraversable(true);
                card.setAccessibleText("Tool: " + ToolMessageContent.summary(part));
                card.setUserData(ToolMessageContent.summary(part));
                messageCards.add(card);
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
            RequestMessage typed = ToolMessageContent.toRequestMessage(stored);
            MessageParts.applyToRequest(typed, stored);
            return typed;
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
            applyFilter();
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
        private final String customInstruction;

        SendTask(ProviderAccount accountValue, String modelValue, String textValue,
                 ToolAwareListener listenerValue, boolean newValue, boolean appendUserValue,
                 boolean toolsSupportedValue, String customInstructionValue) {
            this.account = accountValue;
            this.modelId = modelValue;
            this.text = textValue;
            this.listener = listenerValue;
            this.isNew = newValue;
            this.appendUser = appendUserValue;
            this.toolsSupported = toolsSupportedValue;
            this.customInstruction = customInstructionValue == null
                ? "" : customInstructionValue;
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

    private static final class ToolSetup {

        ProviderAdapter adapter;
        ToolRegistry tools;
        String toolsJson;
        String workspace;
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

    private class PersistAnswer implements Runnable {
        private final Conversation conversation;
        private final String answer;
        private final TokenUsage usage;
        private final boolean failed;
        private final UUID answerConversationId;
        private final MessageMetadata metadata;
        private final String providerAccountId;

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

        private void applyMetadata(ChatMessage message) {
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

    /** Flags a conversation whose answer arrived while another conversation was selected. */
    private class MarkUnread implements Runnable {
        private final UUID conversationId;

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
            if (pendingAssistantMetadata != null && "assistant".equals(message.getRole())) {
                messageMetadata.put(message.getId(), pendingAssistantMetadata);
                pendingAssistantMetadata = null;
            }
        }
    }

    private class ClearPendingMetadata implements Runnable {
        public void run() {
            pendingAssistantMetadata = null;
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
                Platform.runLater(new AppendAttachment(attachment));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not attach file: " + error.getMessage()));
            }
        }
    }

    private class AppendAttachment implements Runnable {
        private final Attachment attachment;

        AppendAttachment(Attachment value) {
            this.attachment = value;
        }

        public void run() {
            addPendingAttachment(this.attachment.getFileName(), this.attachment.getId());
            if (isImageMediaType(this.attachment.getMediaType())
                    && !imageAttachments.containsKey(this.attachment.getFileName())
                    && imageAttachments.size() < MAX_ATTACHMENT_INDEX) {
                imageAttachments.put(this.attachment.getFileName(), this.attachment);
            }
            // The marker travels with the message text, so the model sees it.
            composer.appendText(" [attached: " + this.attachment.getFileName() + "] ");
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

    private class RegenerateWithModelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (lastUserId == null || lastUserPrompt.length() == 0) {
                addToolRow("Nothing to regenerate here.");
                return;
            }
            ArrayList<String> ids = new ArrayList<String>();
            for (int index = 0; index < modelBox.getItems().size(); index++) {
                String id = modelBox.getItems().get(index);
                if (id != null && !id.startsWith("(")) {
                    ids.add(id);
                }
            }
            if (ids.size() == 0) {
                addToolRow("Discover a model first.");
                return;
            }
            String initial = selectedModelId();
            ChoiceDialog<String> dialog = new ChoiceDialog<String>(
                initial == null ? ids.get(0) : initial, ids);
            ThemeManager.install(dialog, state);
            dialog.setTitle("Regenerate with model");
            dialog.setHeaderText("The previous answer is kept in the original branch.");
            String chosen = dialog.showAndWait().orElse("");
            if (chosen.length() == 0) {
                return;
            }
            regenerate(lastUserId, lastUserPrompt, chosen);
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
                String problem = attachmentProblem(chosen.exists(), chosen.isFile(),
                    chosen.length());
                if (problem != null) {
                    addToolRow(chosen.getName() + ": " + problem);
                    return;
                }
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
            // Why: every keystroke would hit the database; wait for a typing pause.
            searchDebounce.playFromStart();
        }
    }

    private class SearchDebounceHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            reloadConversations(0, false);
        }
    }

    private class TagFilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            applyFilter();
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
            templateBox.setVisible(!compact);
            templateBox.setManaged(!compact);
            saveTemplateButton.setVisible(!compact);
            saveTemplateButton.setManaged(!compact);
            deleteTemplateButton.setVisible(!compact);
            deleteTemplateButton.setManaged(!compact);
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

    private void exportConversation(String format) {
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
        if ("markdown".equals(format)) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown", "*.md"));
        } else if ("text".equals(format)) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Text", "*.txt"));
        } else {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        }
        File target = chooser.showSaveDialog(rootPane.getScene().getWindow());
        if (target != null) {
            submitBackground(new ExportTask(conversation.getId(), conversation.getTitle(),
                target.toPath(), format));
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
                lastPresetName = presetList.get(index).getName();
                composer.setText(presetList.get(index).getPrompt());
                composer.requestFocus();
                // Clearing lets the same preset be chosen again and refill the composer.
                presetBox.getSelectionModel().clearSelection();
            }
        }
    }

    private class DeletePresetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = presetBox.getSelectionModel().getSelectedIndex();
            String name = lastPresetName;
            if (index >= 0 && index < presetList.size()) {
                name = presetList.get(index).getName();
            }
            if (name.length() == 0) {
                addToolRow("Select a preset to delete.");
                return;
            }
            submitBackground(new DeletePresetTask(name));
        }
    }

    private class DeletePresetTask implements Runnable {
        private final String name;

        DeletePresetTask(String value) {
            this.name = value;
        }

        public void run() {
            try {
                List<PromptPreset> presets = state.getPromptPresets().load();
                ArrayList<PromptPreset> kept = new ArrayList<PromptPreset>();
                for (int index = 0; index < presets.size(); index++) {
                    if (!presets.get(index).getName().equals(this.name)) {
                        kept.add(presets.get(index));
                    }
                }
                state.getPromptPresets().save(kept);
                Platform.runLater(new PopulatePresets(kept));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not delete preset: "
                    + error.getMessage()));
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

    private class ShowMessageMenuHandler implements EventHandler<ActionEvent> {
        private final ContextMenu menu;
        private final Node anchor;

        ShowMessageMenuHandler(ContextMenu menuValue, Node anchorValue) {
            this.menu = menuValue;
            this.anchor = anchorValue;
        }

        public void handle(ActionEvent event) {
            this.menu.show(this.anchor, Side.BOTTOM, 0, 0);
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
                       boolean assistant, UUID editMessageId, String editText) {
            MenuItem copy = new MenuItem("Copy");
            copy.setOnAction(new CopyMessageHandler(messageText));
            this.getItems().add(copy);
            if (assistant) {
                MenuItem regenerate = new MenuItem("Regenerate");
                regenerate.setOnAction(new RegenerateHandler(previousUserText, previousUserId));
                this.getItems().add(regenerate);
            } else if (editMessageId != null) {
                MenuItem edit = new MenuItem("Edit message");
                edit.setOnAction(new EditMessageHandler(editMessageId, editText));
                this.getItems().add(edit);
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

    private class EditMessageHandler implements EventHandler<ActionEvent> {
        private final UUID messageId;
        private final String text;

        EditMessageHandler(UUID messageIdValue, String textValue) {
            this.messageId = messageIdValue;
            this.text = textValue == null ? "" : textValue;
        }

        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("Open the conversation before editing.");
                return;
            }
            if (activeListener != null && !activeListener.isComplete()) {
                Ui.setStatus(statusLine, "Stop the current response before editing.");
                return;
            }
            TextInputDialog dialog = new TextInputDialog(this.text);
            ThemeManager.install(dialog, state);
            dialog.setTitle("Edit message");
            dialog.setHeaderText("Editing creates a new branch; the original stays intact.");
            String edited = dialog.showAndWait().orElse("").trim();
            if (edited.length() == 0 || edited.equals(this.text)) {
                return;
            }
            submitBackground(new EditMessageTask(conversation.getId(), this.messageId, edited,
                selectedAccount(), selectedModelId()));
        }
    }

    private class EditMessageTask implements Runnable {
        private final UUID conversationId;
        private final UUID messageId;
        private final String text;
        private final ProviderAccount account;
        private final String modelId;

        EditMessageTask(UUID conversationValue, UUID messageValue, String textValue,
                        ProviderAccount accountValue, String modelValue) {
            this.conversationId = conversationValue;
            this.messageId = messageValue;
            this.text = textValue;
            this.account = accountValue;
            this.modelId = modelValue;
        }

        public void run() {
            try {
                UUID branchId = state.getConversationBrancher()
                    .editMessage(this.conversationId, this.messageId, this.text);
                List<Conversation> conversations = state.getConversations()
                    .list(PAGE_SIZE, 0, null, null, null);
                Platform.runLater(new BranchSucceeded(branchId, conversations,
                    this.text, this.account, this.modelId));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not edit message: "
                    + error.getMessage()));
            }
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
            boolean next = !conversation.isArchived();
            conversation.setArchived(next);
            submitBackground(new UpdateFlagTask(conversation.getId(), next, false));
            addToolRow(next ? "Conversation archived." : "Conversation unarchived.");
        }
    }

    private class EditTagsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to tag.");
                return;
            }
            ArrayList<String> existing =
                ConversationTags.tagsOf(conversation.getMetadataJson());
            TextInputDialog dialog = new TextInputDialog(
                ConversationTags.summarize(existing));
            ThemeManager.install(dialog, state);
            dialog.setTitle("Conversation tags");
            dialog.setHeaderText("Comma-separated tags (leave blank to remove all)");
            String input = dialog.showAndWait().orElse(null);
            if (input == null) {
                return;
            }
            submitBackground(new SaveTagsTask(copyConversation(conversation),
                ConversationTags.parse(input)));
        }
    }

    /** Detached copy so the background save never mutates the object the sidebar reads. */
    private static Conversation copyConversation(Conversation source) {
        Conversation copy = new Conversation();
        copy.setId(source.getId());
        copy.setMode(source.getMode());
        copy.setTitle(source.getTitle());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setUpdatedAt(source.getUpdatedAt());
        copy.setPinned(source.isPinned());
        copy.setArchived(source.isArchived());
        copy.setMetadataJson(source.getMetadataJson());
        return copy;
    }

    private class SaveTagsTask implements Runnable {
        private final Conversation conversation;
        private final ArrayList<String> tags;

        SaveTagsTask(Conversation conversationValue, ArrayList<String> tagsValue) {
            this.conversation = conversationValue;
            this.tags = tagsValue;
        }

        public void run() {
            try {
                this.conversation.setMetadataJson(ConversationTags.withTags(
                    this.conversation.getMetadataJson(), this.tags));
                this.conversation.setUpdatedAt(System.currentTimeMillis());
                state.getConversations().save(this.conversation);
                Platform.runLater(new TagsSaved(this.conversation, this.tags));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not save tags: "
                    + error.getMessage()));
            }
        }
    }

    private class TagsSaved implements Runnable {
        private final Conversation conversation;
        private final ArrayList<String> tags;

        TagsSaved(Conversation conversationValue, ArrayList<String> tagsValue) {
            this.conversation = conversationValue;
            this.tags = tagsValue;
        }

        public void run() {
            Conversation cached = conversationById.get(this.conversation.getId());
            if (cached != null) {
                cached.setMetadataJson(this.conversation.getMetadataJson());
            }
            applyFilter();
            addToolRow(this.tags.size() == 0
                ? "Tags cleared." : "Tags: " + ConversationTags.summarize(this.tags));
        }
    }

    private class NewCollectionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            TextInputDialog dialog = new TextInputDialog();
            ThemeManager.install(dialog, state);
            dialog.setTitle("New collection");
            dialog.setHeaderText("Name this collection");
            String name = dialog.showAndWait().orElse("").trim();
            if (name.length() == 0) {
                return;
            }
            submitBackground(new CreateCollectionTask(name));
        }
    }

    private class CreateCollectionTask implements Runnable {
        private final String name;

        CreateCollectionTask(String value) {
            this.name = value;
        }

        public void run() {
            try {
                state.getConversations().createCollection(this.name);
                Platform.runLater(new AfterCollectionChange(false));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not create collection: "
                    + error.getMessage()));
            }
        }
    }

    private class MoveToCollectionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to move.");
                return;
            }
            if (collectionList.size() == 0) {
                addToolRow("Create a collection first.");
                return;
            }
            ArrayList<String> names = new ArrayList<String>();
            for (int index = 0; index < collectionList.size(); index++) {
                names.add(collectionList.get(index).getName());
            }
            ChoiceDialog<String> dialog = new ChoiceDialog<String>(names.get(0), names);
            ThemeManager.install(dialog, state);
            dialog.setTitle("Move to collection");
            dialog.setHeaderText("Move \"" + conversation.getTitle() + "\" into a collection");
            String chosen = dialog.showAndWait().orElse("");
            for (int index = 0; index < collectionList.size(); index++) {
                ConversationCollection collection = collectionList.get(index);
                if (collection.getName().equals(chosen)) {
                    submitBackground(new AddToCollectionTask(collection.getId(),
                        conversation.getId()));
                    return;
                }
            }
        }
    }

    private class AddToCollectionTask implements Runnable {
        private final UUID collectionId;
        private final UUID conversationId;

        AddToCollectionTask(UUID collectionValue, UUID conversationValue) {
            this.collectionId = collectionValue;
            this.conversationId = conversationValue;
        }

        public void run() {
            try {
                state.getConversations().addToCollection(this.collectionId, this.conversationId);
                Platform.runLater(new AfterCollectionChange(false));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not move conversation: "
                    + error.getMessage()));
            }
        }
    }

    private class DeleteCollectionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            UUID id = activeCollectionId;
            String name = "";
            for (int index = 0; index < collectionList.size(); index++) {
                if (collectionList.get(index).getId().equals(id)) {
                    name = collectionList.get(index).getName();
                }
            }
            if (id == null) {
                addToolRow("Select a collection to delete.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            ThemeManager.install(confirm, state);
            confirm.setTitle("Delete collection");
            confirm.setHeaderText("Delete collection \"" + name + "\"?");
            confirm.setContentText("Its conversations are kept.");
            ButtonType answer = confirm.showAndWait().orElse(ButtonType.CANCEL);
            if (answer == ButtonType.OK) {
                submitBackground(new DeleteCollectionTask(id));
            }
        }
    }

    private class DeleteCollectionTask implements Runnable {
        private final UUID id;

        DeleteCollectionTask(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                state.getConversations().deleteCollection(this.id);
                Platform.runLater(new AfterCollectionChange(true));
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not delete collection: "
                    + error.getMessage()));
            }
        }
    }

    private class AfterCollectionChange implements Runnable {
        private final boolean resetFilter;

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

    private class LoadCollectionsTask implements Runnable {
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

    private class ExportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("json");
        }
    }

    private class ExportMarkdownHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("markdown");
        }
    }

    private class ExportTextHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("text");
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
                } else if (value) {
                    flags.archive(conversationId);
                } else {
                    flags.unarchive(conversationId);
                }
                Platform.runLater(new RefreshSidebar());
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not update conversation: "
                    + error.getMessage()));
            }
        }
    }

    private class RefreshSidebar implements Runnable {
        public void run() {
            reloadConversations(0, false);
        }
    }

    private class ExportTask implements Runnable {
        private final UUID conversationId;
        private final String title;
        private final Path target;
        private final String format;

        ExportTask(UUID idValue, String titleValue, Path targetValue, String formatValue) {
            this.conversationId = idValue;
            this.title = titleValue;
            this.target = targetValue;
            this.format = formatValue;
        }

        public void run() {
            try {
                String content;
                if ("json".equals(this.format)) {
                    content = exporter.export(this.conversationId);
                } else {
                    List<ChatMessage> messages = state.getConversations()
                        .messages(this.conversationId, PAGE_SIZE, Long.MAX_VALUE);
                    content = formatConversation(this.format, this.title, messages);
                }
                Files.write(this.target, content.getBytes(StandardCharsets.UTF_8));
                Platform.runLater(new AddToolEvent(
                    "Conversation exported (" + formatLabel(this.format) + ")."));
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
            applyFilter();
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
        private final Label titleLabel = new Label();
        private final Label badge = new Label();
        private final HBox row = new HBox(6, titleLabel, badge);

        ConversationCell() {
            getStyleClass().add("conversation-row");
            this.row.setAlignment(Pos.CENTER_LEFT);
            this.badge.getStyleClass().add("chip");
        }

        public void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            this.titleLabel.setText(item);
            Conversation conversation = conversationAt(getIndex());
            String badgeText = "";
            if (conversation != null) {
                if (isUnreadConversation(getIndex())) {
                    badgeText = "unread";
                }
                if (conversation.isPinned()) {
                    badgeText = appendBadge(badgeText, "pinned");
                }
                if (conversation.isArchived()) {
                    badgeText = appendBadge(badgeText, "archived");
                }
            }
            this.badge.setText(badgeText);
            this.badge.setVisible(badgeText.length() > 0);
            this.badge.setManaged(badgeText.length() > 0);
            setText(null);
            setGraphic(this.row);
        }
    }

    private class ThreadSearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            refreshThreadSearch();
        }
    }

    private class PreviousMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(-1);
        }
    }

    private class NextMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(1);
        }
    }

    /** Arrow/Page keys move between message cards, Enter enters a card's actions. */
    private class ThreadNavigationHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (messages.getScene() != null) {
                Node owner = messages.getScene().getFocusOwner();
                if (owner instanceof TextInputControl) {
                    return;
                }
            }
            KeyCode code = event.getCode();
            if (code == KeyCode.ENTER) {
                focusCardActions();
                event.consume();
                return;
            }
            if (code == KeyCode.ESCAPE) {
                composer.requestFocus();
                event.consume();
                return;
            }
            int delta = 0;
            if (code == KeyCode.DOWN) {
                delta = 1;
            } else if (code == KeyCode.UP) {
                delta = -1;
            } else if (code == KeyCode.PAGE_DOWN) {
                delta = PAGE_CARDS;
            } else if (code == KeyCode.PAGE_UP) {
                delta = -PAGE_CARDS;
            }
            if (delta != 0) {
                moveCardFocus(delta);
                event.consume();
            }
        }
    }

    private class ComposerDragOverHandler implements EventHandler<DragEvent> {
        public void handle(DragEvent event) {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                event.consume();
            }
        }
    }

    /** Dropped files take the same validated path as the attach file chooser. */
    private class ComposerDropHandler implements EventHandler<DragEvent> {
        public void handle(DragEvent event) {
            Dragboard board = event.getDragboard();
            if (!board.hasFiles()) {
                return;
            }
            boolean accepted = false;
            List<File> files = board.getFiles();
            for (int index = 0; index < files.size(); index++) {
                File file = files.get(index);
                String problem = attachmentProblem(file.exists(), file.isFile(),
                    file.length());
                if (problem != null) {
                    addToolRow(file.getName() + ": " + problem);
                    continue;
                }
                submitBackground(new StoreAttachmentTask(file.toPath()));
                accepted = true;
            }
            event.setDropCompleted(accepted);
            event.consume();
        }
    }

    private void refreshThreadSearchIfActive() {
        String query = threadSearchField.getText();
        if (query != null && query.trim().length() > 0) {
            refreshThreadSearch();
        }
    }

    private void refreshThreadSearch() {
        searchMatchNodes.clear();
        searchMatchIndex = 0;
        String query = threadSearchField.getText();
        ArrayList<String> texts = new ArrayList<String>();
        ArrayList<Node> nodes = new ArrayList<Node>();
        for (int index = 0; index < messages.getChildren().size(); index++) {
            Node child = messages.getChildren().get(index);
            Object data = child.getUserData();
            if (data instanceof String) {
                texts.add((String) data);
                nodes.add(child);
            }
        }
        ArrayList<Integer> matches = matchingTextIndexes(texts, query);
        for (int index = 0; index < matches.size(); index++) {
            searchMatchNodes.add(nodes.get(matches.get(index).intValue()));
        }
        String trimmed = query == null ? "" : query.trim();
        if (searchMatchNodes.size() == 0) {
            matchCountLabel.setText(trimmed.length() == 0 ? "" : "No matches");
            return;
        }
        showMatch();
    }

    private void stepMatch(int delta) {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex + delta, searchMatchNodes.size());
        showMatch();
    }

    private void showMatch() {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex, searchMatchNodes.size());
        for (int index = 0; index < searchMatchNodes.size(); index++) {
            Node node = searchMatchNodes.get(index);
            if (index == searchMatchIndex) {
                if (!node.getStyleClass().contains("focus-visible")) {
                    node.getStyleClass().add("focus-visible");
                }
            } else {
                node.getStyleClass().remove("focus-visible");
            }
        }
        scrollToNode(searchMatchNodes.get(searchMatchIndex));
        matchCountLabel.setText((searchMatchIndex + 1) + " / " + searchMatchNodes.size());
    }

    private void scrollToNode(Node node) {
        double contentHeight = messageScroll.getContent().getBoundsInLocal().getHeight();
        if (contentHeight <= 0) {
            return;
        }
        double value = node.getBoundsInParent().getMinY() / contentHeight;
        if (value < 0) {
            value = 0;
        } else if (value > 1) {
            value = 1;
        }
        messageScroll.setVvalue(value);
    }

    private int focusedCardIndex() {
        if (messages.getScene() == null) {
            return -1;
        }
        Node node = messages.getScene().getFocusOwner();
        while (node != null) {
            int index = messageCards.indexOf(node);
            if (index >= 0) {
                return index;
            }
            node = node.getParent();
        }
        return -1;
    }

    private void moveCardFocus(int delta) {
        int count = messageCards.size();
        if (count == 0) {
            return;
        }
        int currentIndex = focusedCardIndex();
        int target = clampedIndex(currentIndex < 0 ? 0 : currentIndex + delta, count);
        messageCards.get(target).requestFocus();
    }

    private void focusCardActions() {
        int index = focusedCardIndex();
        if (index < 0) {
            return;
        }
        Button action = firstButton(messageCards.get(index));
        if (action != null) {
            action.requestFocus();
        }
    }

    private boolean isUnreadConversation(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return false;
        }
        return unreadConversationIds.contains(conversationIds.get(index));
    }

    static String appendBadge(String current, String next) {
        if (current == null || current.length() == 0) {
            return next;
        }
        return current + " / " + next;
    }

    static String formatLabel(String format) {
        if ("markdown".equals(format)) {
            return "Markdown";
        }
        if ("text".equals(format)) {
            return "text";
        }
        return "JSON";
    }

    /** Formats stored messages as Markdown or plain text; JSON stays with the exporter. */
    static String formatConversation(String format, String title, List<ChatMessage> messages) {
        String heading = title == null || title.length() == 0 ? "Conversation" : title;
        StringBuilder out = new StringBuilder();
        if ("markdown".equals(format)) {
            out.append("# ").append(heading).append("\n\n");
        } else {
            out.append(heading).append("\n\n");
        }
        if (messages == null) {
            return out.toString();
        }
        for (int index = 0; index < messages.size(); index++) {
            ChatMessage message = messages.get(index);
            if (message == null) {
                continue;
            }
            String text = message.getText() == null ? "" : message.getText();
            String speaker = speakerFor(message.getRole());
            if ("markdown".equals(format)) {
                out.append("**").append(speaker).append("**\n\n")
                    .append(text).append("\n\n");
            } else {
                out.append(speaker).append(": ").append(text).append("\n\n");
            }
        }
        return out.toString();
    }

    static String speakerFor(String role) {
        if ("user".equals(role)) {
            return "You";
        }
        if ("assistant".equals(role)) {
            return "Tetherolide";
        }
        if (role == null || role.length() == 0) {
            return "Message";
        }
        return role;
    }

    /** Indexes of texts that contain the query, in order; an empty query matches nothing. */
    static ArrayList<Integer> matchingTextIndexes(List<String> texts, String query) {
        ArrayList<Integer> matches = new ArrayList<Integer>();
        if (texts == null) {
            return matches;
        }
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.length() == 0) {
            return matches;
        }
        for (int index = 0; index < texts.size(); index++) {
            String text = texts.get(index);
            if (text != null && text.toLowerCase(Locale.ROOT).contains(needle)) {
                matches.add(Integer.valueOf(index));
            }
        }
        return matches;
    }

    static int wrapIndex(int index, int count) {
        if (count <= 0) {
            return 0;
        }
        int value = index % count;
        if (value < 0) {
            value += count;
        }
        return value;
    }

    static int clampedIndex(int index, int count) {
        if (count <= 0) {
            return -1;
        }
        if (index < 0) {
            return 0;
        }
        if (index >= count) {
            return count - 1;
        }
        return index;
    }

    /** Null when the file is attachable; otherwise the user-facing reason it is not. */
    static String attachmentProblem(boolean exists, boolean regularFile, long sizeBytes) {
        if (!exists) {
            return "The file no longer exists.";
        }
        if (!regularFile) {
            return "Only regular files can be attached.";
        }
        if (sizeBytes > MAX_ATTACHMENT_BYTES) {
            return "The file is larger than " + formatBytes(MAX_ATTACHMENT_BYTES) + ".";
        }
        return null;
    }

    private static Button firstButton(Node node) {
        if (node instanceof Button) {
            return (Button) node;
        }
        if (node instanceof Parent) {
            Parent parent = (Parent) node;
            List<Node> children = parent.getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                Button found = firstButton(children.get(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private Conversation conversationAt(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return null;
        }
        return conversationById.get(conversationIds.get(index));
    }
}
