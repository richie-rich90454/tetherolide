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

abstract class ChatActions extends ChatPanels {

    class CompareModelsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            openModelComparison();
        }
    }

    void openModelComparison() {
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

    class RegenerateLastHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            regenerate(lastUserId, lastUserPrompt);
        }
    }

    class RegenerateWithModelHandler implements EventHandler<ActionEvent> {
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
            ownDialog(dialog);
            dialog.setTitle("Regenerate with model");
            dialog.setHeaderText("The previous answer is kept in the original branch.");
            String chosen = dialog.showAndWait().orElse("");
            if (chosen.length() == 0) {
                return;
            }
            regenerate(lastUserId, lastUserPrompt, chosen);
        }
    }

    void exportConversation(String format) {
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

    void importConversation() {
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

    class EditMessageHandler implements EventHandler<ActionEvent> {
        final UUID messageId;
        final String text;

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
            ownDialog(dialog);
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

    class EditMessageTask implements Runnable {
        final UUID conversationId;
        final UUID messageId;
        final String text;
        final ProviderAccount account;
        final String modelId;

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

    class PinHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to pin.");
                return;
            }
            boolean next = !conversation.isPinned();
            conversation.setPinned(next);
            submitBackground(new UpdateFlagTask(conversation.getId(),
                next ? ConversationFlag.PIN : ConversationFlag.UNPIN));
            addToolRow(next ? "Conversation pinned." : "Conversation unpinned.");
        }
    }

    class ArchiveHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Conversation conversation = current;
            if (conversation == null) {
                addToolRow("No conversation to archive.");
                return;
            }
            boolean next = !conversation.isArchived();
            conversation.setArchived(next);
            submitBackground(new UpdateFlagTask(conversation.getId(),
                next ? ConversationFlag.ARCHIVE : ConversationFlag.UNARCHIVE));
            addToolRow(next ? "Conversation archived." : "Conversation unarchived.");
        }
    }

    class EditTagsHandler implements EventHandler<ActionEvent> {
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
            ownDialog(dialog);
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
    class SaveTagsTask implements Runnable {
        final Conversation conversation;
        final ArrayList<String> tags;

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

    class TagsSaved implements Runnable {
        final Conversation conversation;
        final ArrayList<String> tags;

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

    class NewCollectionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            TextInputDialog dialog = new TextInputDialog();
            ThemeManager.install(dialog, state);
            ownDialog(dialog);
            dialog.setTitle("New collection");
            dialog.setHeaderText("Name this collection");
            String name = dialog.showAndWait().orElse("").trim();
            if (name.length() == 0) {
                return;
            }
            submitBackground(new CreateCollectionTask(name));
        }
    }

    class CreateCollectionTask implements Runnable {
        final String name;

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

    class MoveToCollectionHandler implements EventHandler<ActionEvent> {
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
            ownDialog(dialog);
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

    class AddToCollectionTask implements Runnable {
        final UUID collectionId;
        final UUID conversationId;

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

    class DeleteCollectionHandler implements EventHandler<ActionEvent> {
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
            ownDialog(confirm);
            confirm.setTitle("Delete collection");
            confirm.setHeaderText("Delete collection \"" + name + "\"?");
            confirm.setContentText("Its conversations are kept.");
            ButtonType answer = confirm.showAndWait().orElse(ButtonType.CANCEL);
            if (answer == ButtonType.OK) {
                submitBackground(new DeleteCollectionTask(id));
            }
        }
    }

    class DeleteCollectionTask implements Runnable {
        final UUID id;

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

    class ExportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("json");
        }
    }

    class ExportMarkdownHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("markdown");
        }
    }

    class ExportTextHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportConversation("text");
        }
    }

    class ImportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            importConversation();
        }
    }

    enum ConversationFlag {
        PIN, UNPIN, ARCHIVE, UNARCHIVE
    }

    class UpdateFlagTask implements Runnable {
        final UUID conversationId;
        final ConversationFlag flag;

        UpdateFlagTask(UUID idValue, ConversationFlag flagValue) {
            this.conversationId = idValue;
            this.flag = flagValue;
        }

        public void run() {
            try {
                applyFlag();
                Platform.runLater(new RefreshSidebar());
            } catch (Exception error) {
                Platform.runLater(new AddToolEvent("Could not update conversation: "
                    + error.getMessage()));
            }
        }

        void applyFlag() {
            if (flag == ConversationFlag.PIN) {
                flags.pin(conversationId);
            } else if (flag == ConversationFlag.UNPIN) {
                flags.unpin(conversationId);
            } else if (flag == ConversationFlag.ARCHIVE) {
                flags.archive(conversationId);
            } else {
                flags.unarchive(conversationId);
            }
        }
    }

    class ExportTask implements Runnable {
        final UUID conversationId;
        final String title;
        final Path target;
        final String format;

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

    class ImportTask implements Runnable {
        final Path source;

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

    class ImportSucceeded implements Runnable {
        final UUID importedId;
        final List<Conversation> conversations;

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

    class ImportFailed implements Runnable {
        final String message;

        ImportFailed(String value) {
            this.message = value;
        }

        public void run() {
            addToolRow("Could not import conversation: " + message);
        }
    }

}
