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

abstract class ChatThread extends ChatActions {

    void configureThreadScroll() {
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
        messageScroll.vvalueProperty().addListener(new ThreadScrollListener());
    }

    /** Shifts the rendered window when the user scrolls to either edge. */
    class ThreadScrollListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (adjustingScroll || streamingActive || newValue == null) {
                return;
            }
            if (threadMessages.size() <= RENDER_WINDOW_SIZE) {
                return;
            }
            double value = newValue.doubleValue();
            if (value <= 0.005) {
                shiftWindow(-RENDER_SHIFT_SIZE);
            } else if (value >= 0.995) {
                shiftWindow(RENDER_SHIFT_SIZE);
            }
        }
    }

    /** Re-renders a bounded window instead of every loaded message. */
    void shiftWindow(int delta) {
        if (streamingActive) {
            return;
        }
        int next = nextWindowStart(windowStart, delta, threadMessages.size(),
            RENDER_WINDOW_SIZE);
        if (next == windowStart) {
            return;
        }
        boolean upward = next < windowStart;
        windowStart = next;
        adjustingScroll = true;
        renderingWindow = true;
        try {
            renderWindow();
            refreshThreadSearch();
            messageScroll.setVvalue(upward ? 1.0 : 0.0);
        } finally {
            renderingWindow = false;
            adjustingScroll = false;
        }
    }

    HBox buildThreadSearchBar() {
        HBox threadSearchBar = new HBox(6);
        threadSearchBar.getStyleClass().add("thread-search-bar");
        threadSearchBar.setAlignment(Pos.CENTER_LEFT);
        threadSearchField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(threadSearchField, Priority.ALWAYS);
        threadSearchBar.getChildren().add(threadSearchField);
        threadSearchBar.getChildren().add(previousMatchButton);
        threadSearchBar.getChildren().add(nextMatchButton);
        threadSearchBar.getChildren().add(matchCountLabel);
        messages.setOnKeyPressed(new ThreadNavigationHandler());
        return threadSearchBar;
    }

    void showEmptyState() {
        EmptyState empty = new EmptyState("chat", "Start a conversation",
            "Ask a question, or pick a starting point.");
        String[] suggestions = new String[] {
            "Summarize a document",
            "Write a small Java function",
            "Explain a concept simply"
        };
        VBox actions = new VBox(2);
        actions.getStyleClass().add("empty-actions");
        for (int index = 0; index < suggestions.length; index++) {
            Button action = new Button(suggestions[index]);
            action.getStyleClass().add("empty-action");
            action.setMaxWidth(Double.MAX_VALUE);
            action.setOnAction(new SuggestionHandler(suggestions[index]));
            FocusSupport.install(action, "Use suggestion: " + suggestions[index]);
            actions.getChildren().add(action);
        }
        empty.getChildren().add(actions);
        messages.getChildren().setAll(empty);
    }

    void clearEmptyState() {
        if (messages.getChildren().size() == 1
                && messages.getChildren().get(0) instanceof EmptyState) {
            messages.getChildren().clear();
        }
    }

    void addEarlierMessagesRow() {
        HBox row = new HBox();
        row.getStyleClass().add("load-earlier-row");
        row.setAlignment(Pos.CENTER);
        Button earlier = new Button("Earlier messages");
        earlier.getStyleClass().addAll("ghost-button", "load-earlier");
        earlier.setOnAction(new EarlierMessagesHandler());
        row.getChildren().add(earlier);
        messages.getChildren().add(row);
    }

    void addLoadEarlierRow() {
        HBox row = new HBox();
        row.getStyleClass().add("load-earlier-row");
        row.setAlignment(Pos.CENTER);
        Button earlier = new Button("Load earlier");
        earlier.getStyleClass().addAll("ghost-button", "load-earlier");
        earlier.setOnAction(new LoadEarlierHandler());
        row.getChildren().add(earlier);
        messages.getChildren().add(row);
    }

    class EarlierMessagesHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            shiftWindow(-RENDER_SHIFT_SIZE);
        }
    }

    /** Regenerate acts on the last user turn even when it scrolled out of the window. */
    void refreshLastUserFromThread() {
        int index = previousUserIndex(threadMessages, threadMessages.size());
        if (index < 0) {
            lastUserId = null;
            lastUserPrompt = "";
            return;
        }
        ChatMessage message = threadMessages.get(index);
        lastUserId = message.getId();
        lastUserPrompt = stripAttachmentMarkers(message.getText());
    }

    void registerCard(Node card) {
        messageCards.add(card);
        card.focusedProperty().addListener(new CardFocusListener(card));
        if (rovingCardIndex >= messageCards.size()) {
            rovingCardIndex = messageCards.size() - 1;
        }
        if (rovingCardIndex < 0) {
            rovingCardIndex = 0;
        }
        if (!renderingWindow) {
            applyRovingTabIndex();
        }
        // shortcut: direct appends between renders can exceed the window; a reload re-bounds it.
    }

    class CardFocusListener implements ChangeListener<Boolean> {
        final Node card;

        CardFocusListener(Node value) {
            this.card = value;
        }

        public void changed(ObservableValue<? extends Boolean> source,
                            Boolean oldValue, Boolean newValue) {
            if (!newValue.booleanValue()) {
                return;
            }
            int index = messageCards.indexOf(this.card);
            if (index >= 0) {
                rovingCardIndex = index;
                applyRovingTabIndex();
            }
        }
    }

    /** One Tab stop for the whole thread; arrows move the roving focus. */
    void applyRovingTabIndex() {
        for (int index = 0; index < messageCards.size(); index++) {
            setCardTraversable(messageCards.get(index), index == rovingCardIndex);
        }
    }

    /** Only the roving card is a Tab stop; Enter reaches its actions instead. */
    void setCardTraversable(Node node, boolean traversable) {
        node.setFocusTraversable(traversable);
        if (node instanceof Parent) {
            Parent parent = (Parent) node;
            List<Node> children = parent.getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                setCardTraversable(children.get(index), false);
            }
        }
    }

    Label createMessageCard(String role, String text, String cardStyle,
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
        registerCard(card);
        messages.getChildren().add(row);
        noteAppendedRow(row);
        return body;
    }

    Node renderMarkdown(String text) {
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

    void attachMessageActions(VBox card, String messageText,
                                      String previousUserText, UUID previousUserId,
                                      boolean assistant, UUID editMessageId, String editText) {
        MessageActions menu = new MessageActions(messageText, previousUserText,
            previousUserId, assistant, editMessageId, editText);
        card.setOnContextMenuRequested(new MessageMenuHandler(menu));
        FocusSupport.track(card);
        // A visible button keeps the same menu reachable from the keyboard.
        Button more = new Button("More");
        more.getStyleClass().add("ghost-button");
        FocusSupport.install(more, "Message actions");
        more.setOnAction(new ShowMessageMenuHandler(menu, more));
        HBox actions = new HBox(more);
        actions.getStyleClass().add("message-actions");
        actions.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().add(actions);
    }

    ArrayList<String> extractAttachmentNames(String text) {
        return attachmentMarkerNames(text);
    }

    String stripAttachmentMarkers(String text) {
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

    void addUserCard(String text) {
        addUserCard(text, null);
    }

    void addUserCard(String text, ChatMessage message) {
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
    }

    /** Renders the non-text parts the chat view understands: images, code, documents. */
    void appendTypedPartPreviews(VBox card, ChatMessage message) {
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

    Node imagePartNode(MessagePart part) {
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
    Node mediaPartNode(MessagePart part) {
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

    class AttachmentPreviewHandler implements EventHandler<ActionEvent> {
        final Button toggle;
        final Label body;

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

    Label addAssistantCard(String text) {
        Label body = createMessageCard("Tetherolide", text, "message-assistant",
            Pos.CENTER_LEFT, Double.MAX_VALUE);
        messageScroll.setVvalue(1.0);
        return body;
    }

    /**
     * Streaming bubble: deltas are appended as Text nodes, so each update costs the delta
     * instead of copying and re-wrapping the whole accumulated answer.
     */
    TextFlow addAssistantStreamCard() {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("message-text");
        Label roleLabel = new Label("Tetherolide");
        roleLabel.getStyleClass().add("message-role");
        VBox card = new VBox(6, roleLabel, flow);
        card.getStyleClass().addAll("card", "message-card", "message-assistant",
            "streaming-card");
        card.setMaxWidth(Double.MAX_VALUE);
        card.setFocusTraversable(true);
        card.setAccessibleText("Tetherolide: streaming response");
        HBox row = new HBox(card);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setUserData("");
        registerCard(card);
        messages.getChildren().add(row);
        noteAppendedRow(row);
        messageScroll.setVvalue(1.0);
        return flow;
    }

    void addAssistantMarkdownCard(String text, String previousUserText,
                                          UUID previousUserId) {
        addAssistantMarkdownCard(text, previousUserText, previousUserId, null);
    }

    void addAssistantMarkdownCard(String text, String previousUserText,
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
    }

    void renderFinalAnswer(String answer) {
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
    Node attachmentChip(String name) {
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

    /** Collapsible metadata keeps model, usage, latency, and finish reason out of the way. */
    void appendMetadataRow(VBox card, MessageMetadata meta) {
        if (card == null || meta == null) {
            return;
        }
        String text = meta.format();
        if (text.length() == 0) {
            return;
        }
        Label detail = Ui.muted(text);
        detail.getStyleClass().add("message-metadata");
        detail.setVisible(false);
        detail.setManaged(false);
        Button toggle = new Button("Details");
        toggle.getStyleClass().addAll("ghost-button", "message-details-toggle");
        toggle.setOnAction(new MetadataToggleHandler(toggle, detail));
        FocusSupport.install(toggle, "Show message metadata");
        HBox row = new HBox(toggle);
        row.getStyleClass().add("message-metadata-row");
        row.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().add(row);
        card.getChildren().add(detail);
    }

    class MetadataToggleHandler implements EventHandler<ActionEvent> {
        final Button toggle;
        final Label detail;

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

    class LoadMessages implements Runnable {
        final UUID id;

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

    class PopulateMessages implements Runnable {
        final List<ChatMessage> loaded;
        final UUID conversationId;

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
    void loadEarlier() {
        UUID id = threadConversationId;
        long boundary = oldestLoadedSequence;
        if (id == null || boundary <= 1) {
            return;
        }
        submitBackground(new LoadEarlierMessages(id, boundary));
    }

    class LoadEarlierHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            loadEarlier();
        }
    }

    class LoadEarlierMessages implements Runnable {
        final UUID id;
        final long boundary;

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

    class PrependEarlier implements Runnable {
        final List<ChatMessage> older;
        final UUID id;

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
            windowStart = 0;
            adjustingScroll = true;
            renderingWindow = true;
            try {
                renderWindow();
                refreshThreadSearch();
            } finally {
                renderingWindow = false;
                adjustingScroll = false;
            }
            // Show the newly loaded older block instead of jumping to the bottom.
            messageScroll.setVvalue(0.0);
        }
    }

    boolean addTypedToolMessage(ChatMessage message, String previousUserText,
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
                registerCard(card);
                messages.getChildren().add(card);
                noteAppendedRow(card);
            }
            messageScroll.setVvalue(1.0);
            return true;
        } catch (java.io.IOException error) {
            return false;
        }
    }

    class ShowMessageMenuHandler implements EventHandler<ActionEvent> {
        final ContextMenu menu;
        final Node anchor;

        ShowMessageMenuHandler(ContextMenu menuValue, Node anchorValue) {
            this.menu = menuValue;
            this.anchor = anchorValue;
        }

        public void handle(ActionEvent event) {
            this.menu.show(this.anchor, Side.BOTTOM, 0, 0);
        }
    }

    class MessageMenuHandler implements EventHandler<ContextMenuEvent> {
        final ContextMenu menu;

        MessageMenuHandler(ContextMenu value) {
            this.menu = value;
        }

        public void handle(ContextMenuEvent event) {
            menu.show((Node) event.getSource(), event.getScreenX(), event.getScreenY());
        }
    }

    class MessageActions extends ContextMenu {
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

    class CopyMessageHandler implements EventHandler<ActionEvent> {
        final String text;

        CopyMessageHandler(String value) {
            this.text = value == null ? "" : value;
        }

        public void handle(ActionEvent event) {
            ClipboardContent content = new ClipboardContent();
            content.putString(this.text);
            Clipboard.getSystemClipboard().setContent(content);
        }
    }

    class RegenerateHandler implements EventHandler<ActionEvent> {
        final String previousUserText;
        final UUID previousUserId;

        RegenerateHandler(String value, UUID userIdValue) {
            this.previousUserText = value == null ? "" : value;
            this.previousUserId = userIdValue;
        }

        public void handle(ActionEvent event) {
            regenerate(this.previousUserId, this.previousUserText);
        }
    }

    class ThreadSearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            refreshThreadSearch();
        }
    }

    class PreviousMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(-1);
        }
    }

    class NextMatchHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            stepMatch(1);
        }
    }

    /** Arrow/Page keys move between message cards, Enter enters a card's actions. */
    class ThreadNavigationHandler implements EventHandler<KeyEvent> {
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

    void refreshThreadSearchIfActive() {
        String query = threadSearchField.getText();
        if (query != null && query.trim().length() > 0) {
            refreshThreadSearch();
        }
    }

    void refreshThreadSearch() {
        for (int index = 0; index < searchMatchNodes.size(); index++) {
            Node node = searchMatchNodes.get(index);
            node.getStyleClass().remove("focus-visible");
            node.getStyleClass().remove("thread-search-hit");
        }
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

    void stepMatch(int delta) {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex + delta, searchMatchNodes.size());
        showMatch();
    }

    void showMatch() {
        if (searchMatchNodes.size() == 0) {
            return;
        }
        searchMatchIndex = wrapIndex(searchMatchIndex, searchMatchNodes.size());
        for (int index = 0; index < searchMatchNodes.size(); index++) {
            Node node = searchMatchNodes.get(index);
            node.getStyleClass().remove("thread-search-hit");
            if (index == searchMatchIndex) {
                if (!node.getStyleClass().contains("focus-visible")) {
                    node.getStyleClass().add("focus-visible");
                }
                node.getStyleClass().add("thread-search-hit");
            } else {
                node.getStyleClass().remove("focus-visible");
            }
        }
        scrollToNode(searchMatchNodes.get(searchMatchIndex));
        matchCountLabel.setText((searchMatchIndex + 1) + " / " + searchMatchNodes.size());
    }
    void scrollToNode(Node node) {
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
        boolean previous = adjustingScroll;
        adjustingScroll = true;
        try {
            messageScroll.setVvalue(value);
        } finally {
            adjustingScroll = previous;
        }
    }

    int focusedCardIndex() {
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

    void moveCardFocus(int delta) {
        int count = messageCards.size();
        if (count == 0) {
            return;
        }
        int currentIndex = focusedCardIndex();
        int target = clampedIndex(currentIndex < 0 ? 0 : currentIndex + delta, count);
        messageCards.get(target).requestFocus();
    }

    void focusCardActions() {
        int index = focusedCardIndex();
        if (index < 0) {
            return;
        }
        Button action = firstButton(messageCards.get(index));
        if (action != null) {
            action.requestFocus();
        }
    }


    void openConversationMessages(UUID id) {
        submitBackground(new LoadMessages(id));
    }
}
