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
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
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

abstract class ChatCore {

    static final int PAGE_SIZE = 100;
    static final int SEARCH_DEBOUNCE_MILLIS = 200;
    static final int MAX_SEARCH_CHARS = 400;
    static final int NARROW_WIDTH = 820;
    static final double SIDEBAR_WIDTH = 270;
    static final double THREAD_WIDTH = 900;
    static final double COMPOSER_WIDTH = 960;
    static final int MAX_SYSTEM_INSTRUCTION = 4000;
    static final int MAX_PREVIEW_DIMENSION = 480;
    static final long MAX_PREVIEW_BYTES = 8L * 1024L * 1024L;
    static final int MAX_ATTACHMENT_INDEX = 500;
    static final long MAX_ATTACHMENT_BYTES = 64L * 1024L * 1024L;
    static final int PAGE_CARDS = 5;
    static final int RENDER_WINDOW_SIZE = 40;
    static final int RENDER_SHIFT_SIZE = 20;
    static final int STREAM_FLUSH_MILLIS = 60;
    static final int STREAM_COALESCE_NODES = 24;
    static final String SYSTEM_INSTRUCTION_KEY = "chat.systemInstruction";
    static final String PROMPT_TEMPLATES_KEY = "chat.promptTemplates";
    static final String BASE_SYSTEM_INSTRUCTION =
        "You are Tetherolide, a helpful local-first assistant. "
            + "Use clear Markdown and concise answers.";
    static final String FILTER_ALL = "All";
    static final String FILTER_PINNED = "Pinned";
    static final String FILTER_ARCHIVED = "Archived";

    AppState state;
    ConversationExporter exporter;
    ConversationFlags flags;
    final ObservableList<String> titles = FXCollections.observableArrayList();
    final ArrayList<Conversation> cachedConversations = new ArrayList<Conversation>();
    final ArrayList<String> lowerTitles = new ArrayList<String>();
    final ArrayList<UUID> conversationIds = new ArrayList<UUID>();
    final HashMap<UUID, Conversation> conversationById = new HashMap<UUID, Conversation>();
    final HashMap<UUID, Integer> conversationIndexById = new HashMap<UUID, Integer>();
    final ArrayList<ChatMessage> threadMessages = new ArrayList<ChatMessage>();
    UUID threadConversationId;
    long oldestLoadedSequence;
    boolean hasEarlierMessages;
    final ListView<String> conversationList = new ListView<String>(titles);
    final TextField searchField = new TextField();
    final PauseTransition searchDebounce =
        new PauseTransition(Duration.millis(SEARCH_DEBOUNCE_MILLIS));
    final ComboBox<String> conversationFilter = new ComboBox<String>();
    final ComboBox<String> collectionFilter = new ComboBox<String>();
    final Button loadMoreButton = new Button("Load more");
    final ArrayList<ConversationCollection> collectionList =
        new ArrayList<ConversationCollection>();
    UUID activeCollectionId;
    boolean hasMoreConversations;
    boolean updatingCollections;
    int conversationRequestId;
    final VBox messages = new VBox(18);
    final ScrollPane messageScroll = new ScrollPane();
    final TextField threadSearchField = new TextField();
    final Button previousMatchButton = new Button("Previous");
    final Button nextMatchButton = new Button("Next");
    final Label matchCountLabel = new Label("");
    final ArrayList<Node> messageCards = new ArrayList<Node>();
    final ArrayList<Node> searchMatchNodes = new ArrayList<Node>();
    final ArrayList<String> shownAttachmentNames = new ArrayList<String>();
    int searchMatchIndex;
    int windowStart;
    int rovingCardIndex;
    boolean renderingWindow;
    boolean adjustingScroll;
    final HashSet<UUID> unreadConversationIds = new HashSet<UUID>();
    volatile UUID activeAnswerConversationId;
    final TextArea composer = new TextArea();
    final HBox composerAttachments = new HBox(6);
    final ComboBox<String> accountBox = new ComboBox<String>();
    final ComboBox<String> modelBox = new ComboBox<String>();
    final ComboBox<String> presetBox = new ComboBox<String>();
    final ComboBox<String> templateBox = new ComboBox<String>();
    final TextField tagFilterField = new TextField();
    final CheckBox workspaceTools = new CheckBox("Tools");
    final ArrayList<ProviderAccount> accountList = new ArrayList<ProviderAccount>();
    final ArrayList<ModelDescriptor> modelList = new ArrayList<ModelDescriptor>();
    final ArrayList<PromptPreset> presetList = new ArrayList<PromptPreset>();
    final ArrayList<PromptTemplates.PromptTemplate> templateList =
        new ArrayList<PromptTemplates.PromptTemplate>();
    final HashMap<UUID, MessageMetadata> messageMetadata =
        new HashMap<UUID, MessageMetadata>();
    MessageMetadata pendingAssistantMetadata;
    long answerStartedAt;
    String activeModelId = "";
    String activeProviderAccountId = "";
    final ArrayList<String> pendingAttachmentNames = new ArrayList<String>();
    final ArrayList<UUID> pendingAttachmentIds = new ArrayList<UUID>();
    final Label chatTitle = new Label("New conversation");
    final Label accountChip = Ui.chip("No account");
    final Label modelChip = Ui.chip("No model");
    final Label usageLabel = new Label("Tokens: 0");
    final Label statusLine = Ui.status("");
    final Button savePresetButton = new Button("Save preset");
    final Button deletePresetButton = new Button("Delete preset");
    final Button saveTemplateButton = new Button("Save template");
    final Button deleteTemplateButton = new Button("Delete template");
    final Label streamingLabel = new Label("Thinking...");
    final Button conversationsButton = new Button("Conversations");
    final Button contextButton = new Button("Context");
    final Button instructionButton = new Button("Instructions");
    final Button saveInstructionButton = new Button("Save instruction");
    final VBox contextPanel = new VBox(4);
    final VBox instructionPanel = new VBox(6);
    final TextArea systemInstructionField = new TextArea();
    final Label instructionStatus = Ui.status("");
    final HashMap<String, Attachment> imageAttachments = new HashMap<String, Attachment>();
    final HashMap<UUID, Attachment> attachmentById = new HashMap<UUID, Attachment>();
    final Button stopButton = new Button("Stop", AppIcons.create("stop"));
    final Button sendButton = new Button("Send", AppIcons.create("send"));
    final MenuButton moreButton = new MenuButton("More");
    final MenuItem regenerateWithModelItem = new MenuItem("Regenerate with model...");
    final MenuItem editTagsItem = new MenuItem("Edit tags...");
    final MenuItem pinItem = new MenuItem("Pin / unpin conversation");
    final MenuItem archiveItem = new MenuItem("Archive conversation");
    final MenuItem newCollectionItem = new MenuItem("New collection");
    final MenuItem moveToCollectionItem = new MenuItem("Move to collection");
    final MenuItem deleteCollectionItem = new MenuItem("Delete collection");
    final MenuItem compareModelsItem = new MenuItem("Compare models");
    final MenuItem exportItem = new MenuItem("Export conversation (JSON)");
    final MenuItem exportMarkdownItem = new MenuItem("Export conversation (Markdown)");
    final MenuItem exportTextItem = new MenuItem("Export conversation (text)");
    SplitPane rootPane;
    VBox sidebarPane;
    boolean sidebarVisible = true;
    boolean dividerInitialized = false;
    double savedDivider = 0.24;
    volatile Conversation current;
    volatile InferenceHandle activeHandle;
    volatile Node activeBubble;
    volatile VBox activeCard;
    volatile ChatStreamListener activeListener;
    final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    boolean streamFinalized = true;
    boolean streamingActive;
    boolean initialLoadPending = true;
    boolean loadingModels;
    boolean updatingPresets;
    String lastPresetName = "";
    String lastTemplateName = "";
    String activeUserPrompt = "";
    volatile UUID activeUserId;
    UUID lastUserId;
    String lastUserPrompt = "";
    String lastUsageText = "";
    volatile boolean pendingRegenerate;
    volatile UUID pendingBranchId;
    volatile ProviderAccount pendingAccount;
    volatile String pendingModelId;
    volatile String pendingText;
    volatile boolean pendingToolsSupported;
    volatile ContextReport lastContextReport;
    CacheKeyPlan previousCacheKeyPlan = CacheKeyPlan.empty();
    String appliedSystemInstruction = "";

    /** Send stays disabled while a load is pending or there is nothing to send to. */
    static boolean sendEnabled(boolean streaming, boolean initialLoading,
                               boolean modelsLoading, int accountCount,
                               boolean modelSelected) {
        return !streaming && !initialLoading && !modelsLoading
            && accountCount > 0 && modelSelected;
    }

    void updateSendAvailability() {
        sendButton.setDisable(!sendEnabled(streamingActive, initialLoadPending,
            loadingModels, accountList.size(), selectedModelId() != null));
        modelBox.setDisable(loadingModels);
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

    /** Short, stable age for a conversation row: minutes, hours, days, then a date. */
    static String relativeTime(long now, long then) {
        long delta = now - then;
        if (delta < 0L) {
            delta = 0L;
        }
        long minutes = delta / 60000L;
        if (minutes < 1L) {
            return "Just now";
        }
        if (minutes < 60L) {
            return minutes + "m ago";
        }
        long hours = minutes / 60L;
        if (hours < 24L) {
            return hours + "h ago";
        }
        long days = hours / 24L;
        if (days < 7L) {
            return days + "d ago";
        }
        java.time.ZonedDateTime date = java.time.Instant.ofEpochMilli(then)
            .atZone(java.time.ZoneId.systemDefault());
        return date.getDayOfMonth() + " " + monthShort(date.getMonthValue())
            + " " + date.getYear();
    }

    static String monthShort(int month) {
        String[] names = { "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec" };
        if (month < 1 || month > 12) {
            return "";
        }
        return names[month - 1];
    }

    /** One spoken summary for a conversation row, so status is not color-only. */
    static String conversationAccessibleText(String title, boolean unread,
                                             boolean pinned, boolean archived) {
        StringBuilder text = new StringBuilder(
            title == null || title.length() == 0 ? "Conversation" : title);
        if (unread) {
            text.append(", unread");
        }
        if (pinned) {
            text.append(", pinned");
        }
        if (archived) {
            text.append(", archived");
        }
        return text.toString();
    }

    /** Names carried by {@code [attached: name]} markers, in order. */
    static ArrayList<String> attachmentMarkerNames(String text) {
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
            int end = text.indexOf(']', start + marker.length());
            if (end < 0) {
                break;
            }
            names.add(text.substring(start + marker.length(), end).trim());
            from = end + 1;
        }
        return names;
    }

    /** Removes the first marker for {@code name}, keeping the rest of the draft intact. */
    static String removeAttachmentMarker(String text, String name) {
        if (text == null) {
            return "";
        }
        if (name == null) {
            return text;
        }
        String marker = "[attached: " + name + "]";
        int start = text.indexOf(marker);
        if (start < 0) {
            return text;
        }
        int end = start + marker.length();
        String before = text.substring(0, start);
        String after = text.substring(end);
        if (after.startsWith(" ")) {
            after = after.substring(1);
        } else if (before.endsWith(" ")) {
            before = before.substring(0, before.length() - 1);
        }
        return before + after;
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

    void addToolRow(String text) {
        Label row = new Label(text);
        row.getStyleClass().addAll("message-tool", "message-text", "label-muted");
        row.setWrapText(true);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setUserData(text == null ? "" : text);
        messages.getChildren().add(row);
        noteAppendedRow(row);
        messageScroll.setVvalue(1.0);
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

    void updateHeader() {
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
    String selectedModelId() {
        String model = modelBox.getSelectionModel().getSelectedItem();
        if (model == null || model.startsWith("(")) {
            // why: placeholder rows are not real model ids.
            return null;
        }
        return model;
    }

    boolean selectedModelSupportsTools() {
        int index = modelBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= modelList.size()) {
            return false;
        }
        return !workspaceTools.isDisable() && workspaceTools.isSelected();
    }

    static final class ContextReport {

        final String[] labels;
        final long[] counts;
        final long prefixTokens;
        final long totalTokens;
        final int droppedMessages;
        final int messageCount;
        final boolean exact;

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

    static long tokenCount(TokenizerAdapter adapter, String text) {
        if (adapter == null || text == null || text.length() == 0) {
            return 0L;
        }
        return adapter.count(text).getCount();
    }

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
        // why: no problem found, the instruction is safe to store.
        return null;
    }

    static boolean looksLikeSecret(String lower) {
        return containsSecretToken(lower, "sk-") || lower.indexOf("api_key") >= 0
            || lower.indexOf("api-key") >= 0 || lower.indexOf("apikey") >= 0
            || lower.indexOf("password=") >= 0 || lower.indexOf("secret=") >= 0
            || lower.indexOf("bearer ") >= 0 || lower.indexOf("-----begin") >= 0;
    }

    static boolean containsSecretToken(String lower, String token) {
        int index = lower.indexOf(token);
        while (index >= 0) {
            if (index == 0 || !Character.isLetterOrDigit(lower.charAt(index - 1))) {
                return true;
            }
            index = lower.indexOf(token, index + 1);
        }
        return false;
    }

    ProviderAccount selectedAccount() {
        int index = accountBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accountList.size()) {
            if (accountList.size() > 0) {
                accountBox.getSelectionModel().select(0);
                return accountList.get(0);
            }
            // why: no account is configured.
            return null;
        }
        return accountList.get(index);
    }

    class AddToolEvent implements Runnable {
        final String detail;

        AddToolEvent(String value) {
            this.detail = value;
        }

        public void run() {
            addToolRow(detail);
        }
    }

    /** A load failure shown both in the thread and in the status line. */
    class ReportProblem implements Runnable {
        final String detail;

        ReportProblem(String value) {
            this.detail = value;
        }

        public void run() {
            addToolRow(detail);
            Ui.setStatusError(statusLine, detail);
        }
    }

    static Conversation copyConversation(Conversation source) {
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

    /** Adds one freshly appended row to an active search without rescanning the thread. */
    void noteAppendedRow(Node row) {
        if (renderingWindow || row == null) {
            return;
        }
        String query = threadSearchField.getText();
        if (query == null || query.trim().length() == 0) {
            return;
        }
        Object data = row.getUserData();
        if (!(data instanceof String) || !textMatchesQuery((String) data, query)) {
            return;
        }
        searchMatchNodes.add(row);
        if (searchMatchNodes.size() == 1) {
            showMatch();
        } else {
            matchCountLabel.setText((searchMatchIndex + 1) + " / "
                + searchMatchNodes.size());
        }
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

    /** Clamps a requested window start to a valid slice of the loaded messages. */
    static int windowStartFor(int messageCount, int requestedStart, int windowSize) {
        if (messageCount <= 0 || windowSize <= 0) {
            return 0;
        }
        int maxStart = messageCount - windowSize;
        if (maxStart < 0) {
            maxStart = 0;
        }
        if (requestedStart < 0) {
            return 0;
        }
        if (requestedStart > maxStart) {
            return maxStart;
        }
        return requestedStart;
    }

    static int nextWindowStart(int currentStart, int delta, int messageCount, int windowSize) {
        return windowStartFor(messageCount, currentStart + delta, windowSize);
    }

    /** True when the text contains the trimmed query, ignoring case. */
    static boolean textMatchesQuery(String text, String query) {
        if (text == null) {
            return false;
        }
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.length() == 0) {
            return false;
        }
        return text.toLowerCase(Locale.ROOT).contains(needle);
    }

    /** Index of the last user message before the given position, or -1. */
    static int previousUserIndex(List<ChatMessage> messages, int before) {
        if (messages == null) {
            return -1;
        }
        int start = before > messages.size() ? messages.size() : before;
        for (int index = start - 1; index >= 0; index--) {
            ChatMessage message = messages.get(index);
            if (message != null && "user".equals(message.getRole())) {
                return index;
            }
        }
        return -1;
    }

    /** Compares the marker names currently on screen with a fresh parse. */
    static boolean attachmentMarkersChanged(List<String> shown, List<String> next) {
        if (shown == null || next == null) {
            return shown != next;
        }
        if (shown.size() != next.size()) {
            return true;
        }
        for (int index = 0; index < shown.size(); index++) {
            if (!shown.get(index).equals(next.get(index))) {
                return true;
            }
        }
        return false;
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
    static String attachmentProblem(Boolean exists, Boolean regularFile, long sizeBytes) {
        // why: Boolean keeps the checks boxed so the pair stays a single flag-style parameter.
        if (!Boolean.TRUE.equals(exists)) {
            return "The file no longer exists.";
        }
        if (!Boolean.TRUE.equals(regularFile)) {
            return "Only regular files can be attached.";
        }
        if (sizeBytes > MAX_ATTACHMENT_BYTES) {
            return "The file is larger than " + formatBytes(MAX_ATTACHMENT_BYTES) + ".";
        }
        // why: the file passed every check and is attachable.
        return null;
    }

    static Button firstButton(Node node) {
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
        // why: no button exists below this node.
        return null;
    }


    /** The window that owns chat dialogs, or null before the view is attached. */
    Window ownerWindow() {
        if (rootPane != null && rootPane.getScene() != null) {
            return rootPane.getScene().getWindow();
        }
        if (composer.getScene() != null) {
            return composer.getScene().getWindow();
        }
        return null;
    }

    /** Owns a dialog by the chat window so it stays on top of the right stage. */
    void ownDialog(Dialog<?> dialog) {
        if (dialog == null) {
            return;
        }
        Window owner = ownerWindow();
        if (owner != null) {
            dialog.initOwner(owner);
        }
    }

    /** Inline errors are plain text that screen readers announce when it changes. */
    void configureErrorAnnouncements() {
        statusLine.setAccessibleRole(AccessibleRole.TEXT);
        statusLine.textProperty().addListener(new TextAnnouncer(statusLine));
        instructionStatus.setAccessibleRole(AccessibleRole.TEXT);
        instructionStatus.textProperty().addListener(new TextAnnouncer(instructionStatus));
    }

    class TextAnnouncer implements ChangeListener<String> {
        final Node node;

        TextAnnouncer(Node value) {
            this.node = value;
        }

        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            this.node.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        }
    }

    class SuggestionHandler implements EventHandler<ActionEvent> {
        final String suggestion;

        SuggestionHandler(String value) {
            this.suggestion = value;
        }

        public void handle(ActionEvent event) {
            composer.setText(suggestion);
            composer.requestFocus();
            composer.positionCaret(suggestion.length());
        }
    }

    abstract MessageMetadata metadataFor(ChatMessage message);

    abstract void openConversationMessages(UUID id);

    abstract void regenerate(UUID userMessageId, String previousUserText, String modelOverride);

    abstract void submitBackground(Runnable task);

    abstract void refreshMoreMenu();

    abstract void renderThread();

    abstract void renderWindow();

    abstract void showMatch();

    abstract void beginRegeneration();

    abstract void regenerate(UUID userMessageId, String previousUserText);
}
