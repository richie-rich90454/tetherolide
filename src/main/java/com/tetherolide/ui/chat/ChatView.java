package com.tetherolide.ui.chat;

import com.tetherolide.app.AppState;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.ui.components.UiThreadFactory;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Chat environment with paginated history and coalesced streaming updates. */
public class ChatView {

    private static final int PAGE_SIZE = 100;

    private final AppState state;
    private final ObservableList<String> titles = FXCollections.observableArrayList();
    private final ArrayList<UUID> conversationIds = new ArrayList<UUID>();
    private final ListView<String> conversationList = new ListView<String>(titles);
    private final VBox messages = new VBox(8);
    private final ScrollPane messageScroll = new ScrollPane(messages);
    private final TextArea composer = new TextArea();
    private final ComboBox<String> accountBox = new ComboBox<String>();
    private final ComboBox<String> modelBox = new ComboBox<String>();
    private final ArrayList<ProviderAccount> accountList = new ArrayList<ProviderAccount>();
    private final ArrayList<ModelDescriptor> modelList = new ArrayList<ModelDescriptor>();
    private final Label usageLabel = new Label("Tokens: 0");
    private final ExecutorService background = Executors.newSingleThreadExecutor(
        new UiThreadFactory("chat"));
    private volatile Conversation current;
    private volatile InferenceHandle activeHandle;
    private volatile Label activeBubble;
    private volatile ChatStreamListener activeListener;

    public ChatView(AppState stateValue) {
        this.state = stateValue;
        background.execute(new InitialLoad());
    }

    public Parent root() {
        SplitPane split = new SplitPane();
        split.getItems().add(sidebar());
        split.getItems().add(center());
        split.setDividerPositions(0.24);
        return split;
    }

    private Parent sidebar() {
        VBox box = new VBox(8, new Label("Conversations"), conversationList,
            newButton("New", new NewConversationHandler()));
        VBox.setVgrow(conversationList, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        conversationList.getSelectionModel().selectedIndexProperty()
            .addListener(new ConversationSelectionListener());
        return box;
    }

    private Parent center() {
        messageScroll.setFitToWidth(true);
        messages.setPadding(new Insets(12));
        composer.setPromptText("Write a message. Shift+Enter adds a line.");
        composer.setPrefRowCount(4);
        Button send = newButton("Send", new SendHandler());
        Button cancel = newButton("Cancel", new CancelHandler());
        HBox modelRow = new HBox(8, accountBox, modelBox, send, cancel);
        HBox bottom = new HBox(8, composer, usageLabel);
        HBox.setHgrow(composer, Priority.ALWAYS);
        VBox box = new VBox(8, modelRow, messageScroll, bottom);
        VBox.setVgrow(messageScroll, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        return box;
    }

    private Button newButton(String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.setOnAction(handler);
        return button;
    }

    private void refreshConversations() {
        final List<Conversation> conversations = state.getConversations().list(PAGE_SIZE, 0);
        Platform.runLater(new PopulateConversations(conversations));
    }

    private void selectConversation(int index) {
        if (index < 0 || index >= conversationIds.size()) {
            return;
        }
        current = findConversation(conversationIds.get(index));
        loadMessages();
    }

    private Conversation findConversation(UUID id) {
        List<Conversation> all = state.getConversations().list(1000, 0);
        for (int index = 0; index < all.size(); index++) {
            if (id.equals(all.get(index).getId())) {
                return all.get(index);
            }
        }
        return null;
    }

    private void loadMessages() {
        if (current == null) {
            messages.getChildren().clear();
            return;
        }
        final List<ChatMessage> loaded = state.getConversations()
            .messages(current.getId(), PAGE_SIZE, Long.MAX_VALUE);
        Platform.runLater(new PopulateMessages(loaded));
    }

    private void populateMessages(List<ChatMessage> loaded) {
        messages.getChildren().clear();
        for (int index = 0; index < loaded.size(); index++) {
            ChatMessage message = loaded.get(index);
            addBubble(message.getRole(), message.getText());
        }
    }

    private void addBubble(String role, String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("message-" + role);
        label.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(label, Priority.NEVER);
        messages.getChildren().add(label);
    }

    private void send() {
        String text = composer.getText().trim();
        if (text.length() == 0 || activeListener != null && !activeListener.isComplete()) {
            return;
        }
        ProviderAccount account = selectedAccount();
        String modelId = modelBox.getSelectionModel().getSelectedItem();
        if (account == null || modelId == null) {
            addBubble("assistant", "Add a provider account and discover a model first.");
            return;
        }
        if (current == null) {
            String title = text.length() > 56 ? text.substring(0, 56) : text;
            current = state.getConversations().create(title, "chat");
            conversationIds.add(0, current.getId());
            titles.add(0, title);
        }
        state.getConversations().append(current.getId(), "user", text);
        addBubble("user", text);
        composer.clear();

        final Label bubble = new Label("...");
        bubble.setWrapText(true);
        bubble.getStyleClass().add("message-assistant");
        bubble.setMaxWidth(Double.MAX_VALUE);
        messages.getChildren().add(bubble);
        activeBubble = bubble;

        final String resolvedModel = state.getProviders().resolveModel(account, modelId);
        final ChatStreamListener listener = new ChatStreamListener(new UpdateBubble());
        activeListener = listener;
        background.execute(new SendTask(account, resolvedModel, text, listener, bubble));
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

    private void refreshModels() {
        final List<ProviderAccount> accounts = state.getProviders().listAccounts();
        Platform.runLater(new PopulateAccounts(accounts));
    }

    private void populateAccounts(List<ProviderAccount> accounts) {
        accountList.clear();
        accountList.addAll(accounts);
        ObservableList<String> names = FXCollections.observableArrayList();
        for (int index = 0; index < accounts.size(); index++) {
            names.add(accounts.get(index).getDisplayName());
        }
        accountBox.setItems(names);
        if (names.size() > 0) {
            accountBox.getSelectionModel().select(0);
        }
        updateModelList();
    }

    private void updateModelList() {
        ProviderAccount account = selectedAccount();
        modelList.clear();
        ObservableList<String> ids = FXCollections.observableArrayList();
        if (account != null) {
            modelList.addAll(state.getProviders().models(account.getId()));
            for (int index = 0; index < modelList.size(); index++) {
                ids.add(modelList.get(index).getId());
            }
        }
        if (ids.isEmpty()) {
            ids.add("(discover models in Providers)");
        }
        modelBox.setItems(ids);
        modelBox.getSelectionModel().select(0);
    }

    private class InitialLoad implements Runnable {
        public void run() {
            refreshConversations();
            refreshModels();
        }
    }

    private class NewConversationHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            current = state.getConversations().create("New conversation", "chat");
            conversationIds.add(0, current.getId());
            titles.add(0, "New conversation");
            messages.getChildren().clear();
        }
    }

    private class CancelHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            InferenceHandle handle = activeHandle;
            if (handle != null) {
                handle.cancel();
            }
        }
    }

    private class SendHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            send();
        }
    }

    private class ConversationSelectionListener implements javafx.beans.value.ChangeListener<Number> {
        public void changed(javafx.beans.value.ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            if (newValue != null) {
                selectConversation(newValue.intValue());
            }
        }
    }

    private class PopulateConversations implements Runnable {
        private final List<Conversation> conversations;
        PopulateConversations(List<Conversation> value) {
            this.conversations = value;
        }
        public void run() {
            titles.clear();
            conversationIds.clear();
            for (int index = 0; index < conversations.size(); index++) {
                Conversation conversation = conversations.get(index);
                titles.add(conversation.getTitle());
                conversationIds.add(conversation.getId());
            }
        }
    }

    private class PopulateMessages implements Runnable {
        private final List<ChatMessage> loaded;
        PopulateMessages(List<ChatMessage> value) {
            this.loaded = value;
        }
        public void run() {
            populateMessages(loaded);
        }
    }

    private class PopulateAccounts implements Runnable {
        private final List<ProviderAccount> accounts;
        PopulateAccounts(List<ProviderAccount> value) {
            this.accounts = value;
        }
        public void run() {
            populateAccounts(accounts);
        }
    }

    private class UpdateBubble implements Runnable {
        public void run() {
            ChatStreamListener listener = activeListener;
            Label bubble = activeBubble;
            if (listener == null || bubble == null || !listener.consumeUpdateFlag()) {
                return;
            }
            bubble.setText(listener.getError() == null ? listener.getText()
                : "Error: " + listener.getError());
            TokenUsage usage = listener.getUsage();
            if (usage != null) {
                usageLabel.setText("Prompt: " + usage.getPromptTokens()
                    + "  Completion: " + usage.getCompletionTokens()
                    + "  Cached: " + usage.getCachedTokens());
                state.getCacheMetrics().record(usage);
            }
            if (listener.isComplete()) {
                String answer = listener.getText();
                if (answer.length() > 0 && current != null) {
                    state.getConversations().append(current.getId(), "assistant", answer);
                }
                activeListener = null;
                activeHandle = null;
            }
        }
    }

    private class SendTask implements Runnable {
        private final ProviderAccount account;
        private final String modelId;
        private final String text;
        private final ChatStreamListener listener;
        private final Label bubble;

        SendTask(ProviderAccount accountValue, String modelValue, String textValue,
                 ChatStreamListener listenerValue, Label bubbleValue) {
            this.account = accountValue;
            this.modelId = modelValue;
            this.text = textValue;
            this.listener = listenerValue;
            this.bubble = bubbleValue;
        }

        public void run() {
            InferenceRequest request = new InferenceRequest();
            request.setAccount(account);
            request.setModelId(modelId);
            request.setBaseUrl(account.getEndpoint());
            request.setStreaming(true);
            request.setMaxTokens(4096);
            request.setCachePrefix(true);
            request.setSystemInstruction("You are Tetherolide, a helpful local-first assistant. "
                + "Use clear Markdown and concise answers.");
            List<ChatMessage> history = current == null
                ? new ArrayList<ChatMessage>()
                : state.getConversations().messages(current.getId(), PAGE_SIZE, Long.MAX_VALUE);
            ContextBuilder builder = new ContextBuilder();
            ContextSnapshot context = builder.build(request.getSystemInstruction(), "", "",
                history, 32000);
            request.setSystemInstruction(context.getPrefix());
            for (int index = 0; index < context.getMessages().size(); index++) {
                String message = context.getMessages().get(index);
                String role = message.startsWith("assistant: ") ? "assistant" : "user";
                int separator = message.indexOf(':');
                request.getMessages().add(new RequestMessage(role,
                    message.substring(Math.min(separator + 2, message.length()))));
            }
            activeHandle = state.getProviders().execute(request, listener);
        }
    }
}
