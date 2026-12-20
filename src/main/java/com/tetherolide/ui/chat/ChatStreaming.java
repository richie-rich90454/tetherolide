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

abstract class ChatStreaming extends ChatThread {

    class InitialLoad implements Runnable {
        public void run() {
            try {
                List<ConversationCollection> collections = state.getConversations()
                    .listCollections(200, 0);
                Platform.runLater(new PopulateCollections(collections));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load collections: "
                    + error.getMessage()));
            }
            try {
                List<ProviderAccount> accounts = state.getProviders().listAccounts();
                Platform.runLater(new PopulateAccounts(accounts));
            } catch (Exception error) {
                Platform.runLater(new AccountsFailed("Could not load accounts: "
                    + error.getMessage()));
            }
            try {
                String instruction = state.getSettings().get(SYSTEM_INSTRUCTION_KEY, "");
                Platform.runLater(new PopulateSystemInstruction(instruction));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load instruction: "
                    + error.getMessage()));
            }
            try {
                List<Attachment> attachments = state.getAttachments().list();
                Platform.runLater(new PopulateAttachmentIndex(attachments));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load attachments: "
                    + error.getMessage()));
            }
            try {
                List<PromptPreset> presets = state.getPromptPresets().load();
                Platform.runLater(new PopulatePresets(presets));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load presets: "
                    + error.getMessage()));
            }
            try {
                String templatesJson = state.getSettings().get(PROMPT_TEMPLATES_KEY, "");
                Platform.runLater(new PopulateTemplates(
                    PromptTemplates.decode(templatesJson)));
            } catch (Exception error) {
                Platform.runLater(new ReportProblem("Could not load templates: "
                    + error.getMessage()));
            }
        }
    }

    /** Caches image metadata by file name so historical markers stay inspectable. */
    class LoadModels implements Runnable {
        final ProviderAccount account;

        LoadModels(ProviderAccount value) {
            this.account = value;
        }

        public void run() {
            try {
                List<ModelDescriptor> models = state.getProviders().models(account.getId());
                Platform.runLater(new PopulateModels(models));
            } catch (Exception error) {
                Platform.runLater(new ModelsFailed(error.getMessage()));
            }
        }
    }

    class PopulateModels implements Runnable {
        final List<ModelDescriptor> models;

        PopulateModels(List<ModelDescriptor> value) {
            this.models = value;
        }

        public void run() {
            loadingModels = false;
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
            updateSendAvailability();
            updateHeader();
            if (modelList.size() == 0) {
                Ui.setStatus(statusLine,
                    "No models discovered for this account. Discover models in Providers.");
            } else if (statusLine.getText() != null
                    && statusLine.getText().startsWith("Loading models")) {
                Ui.setStatus(statusLine, "");
            }
        }
    }

    class ModelsFailed implements Runnable {
        final String message;

        ModelsFailed(String value) {
            this.message = value == null ? "Unknown error" : value;
        }

        public void run() {
            loadingModels = false;
            updateSendAvailability();
            Ui.setStatusError(statusLine, "Could not load models: " + this.message);
        }
    }

    class AccountsFailed implements Runnable {
        final String message;

        AccountsFailed(String value) {
            this.message = value;
        }

        public void run() {
            initialLoadPending = false;
            updateSendAvailability();
            Ui.setStatusError(statusLine, this.message);
        }
    }

    class TrackLastUser implements Runnable {
        final UUID id;

        TrackLastUser(UUID value) {
            this.id = value;
        }

        public void run() {
            lastUserId = this.id;
            refreshMoreMenu();
        }
    }

    static final class ToolSetup {

        ProviderAdapter adapter;
        ToolRegistry tools;
        String toolsJson;
        String workspace;
    }

    class ActiveHandleListener implements ChatToolRunner.HandleListener {
        public void onHandle(InferenceHandle handle) {
            activeHandle = handle;
        }
    }

    class BranchTask implements Runnable {
        final UUID conversationId;
        final UUID userMessageId;
        final String previousUserText;
        final String title;
        final ProviderAccount account;
        final String modelId;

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

    /** Flags a conversation whose answer arrived while another conversation was selected. */
    class AppendThreadMessage implements Runnable {
        final ChatMessage message;
        final UUID conversationId;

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

    class ClearPendingMetadata implements Runnable {
        public void run() {
            pendingAssistantMetadata = null;
        }
    }

}
