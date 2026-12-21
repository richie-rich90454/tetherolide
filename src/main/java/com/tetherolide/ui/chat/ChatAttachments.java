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

abstract class ChatAttachments extends ChatSidebar {

    void addPendingAttachment(String name, UUID attachmentId) {
        synchronized (pendingAttachmentIds) {
            pendingAttachmentNames.add(name);
            pendingAttachmentIds.add(attachmentId);
        }
    }

    void linkPendingAttachments(ChatMessage message, String text) {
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

    class InspectAttachmentHandler implements EventHandler<ActionEvent> {
        final Attachment attachment;

        InspectAttachmentHandler(Attachment value) {
            this.attachment = value;
        }

        public void handle(ActionEvent event) {
            submitBackground(new InspectAttachmentTask(this.attachment));
        }
    }

    class InspectAttachmentTask implements Runnable {
        final Attachment attachment;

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

    class ShowImagePreview implements Runnable {
        final String name;
        final Image image;
        final long size;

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
            ThemeManager.install(dialog, state);
            ownDialog(dialog);
            dialog.setTitle("Image preview");
            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.show();
        }
    }

    class PreviewFailed implements Runnable {
        final String message;

        PreviewFailed(String value) {
            this.message = value;
        }

        public void run() {
            addToolRow("Could not preview image: " + this.message);
        }
    }

    class PopulateAttachmentIndex implements Runnable {
        final List<Attachment> attachments;

        PopulateAttachmentIndex(List<Attachment> value) {
            this.attachments = value;
        }

        public void run() {
            imageAttachments.clear();
            attachmentById.clear();
            if (this.attachments == null) {
                forceRebuildAttachmentChips();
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
            forceRebuildAttachmentChips();
        }
    }

    class StoreAttachmentTask implements Runnable {
        final Path path;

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

    class AppendAttachment implements Runnable {
        final Attachment attachment;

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

    class AttachHandler implements EventHandler<ActionEvent> {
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

    class ComposerDragOverHandler implements EventHandler<DragEvent> {
        public void handle(DragEvent event) {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                event.consume();
            }
        }
    }

    /** Dropped files take the same validated path as the attach file chooser. */
    class ComposerDropHandler implements EventHandler<DragEvent> {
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

    /** Rebuilds the composer chip row only when the markers in the draft change. */
    void rebuildAttachmentChips() {
        ArrayList<String> names = attachmentMarkerNames(composer.getText());
        if (!attachmentMarkersChanged(shownAttachmentNames, names)) {
            return;
        }
        shownAttachmentNames.clear();
        shownAttachmentNames.addAll(names);
        composerAttachments.getChildren().clear();
        for (int index = 0; index < names.size(); index++) {
            composerAttachments.getChildren().add(composerAttachmentChip(names.get(index)));
        }
        boolean any = names.size() > 0;
        composerAttachments.setVisible(any);
        composerAttachments.setManaged(any);
    }

    /** The attachment index changed, so chips may now resolve to preview buttons. */
    void forceRebuildAttachmentChips() {
        shownAttachmentNames.clear();
        rebuildAttachmentChips();
    }

    Node composerAttachmentChip(String name) {
        HBox chip = new HBox(4);
        chip.getStyleClass().add("composer-attachment");
        Label label = new Label(name);
        label.getStyleClass().add("composer-attachment-name");
        Button remove = new Button("x");
        remove.getStyleClass().add("composer-attachment-remove");
        remove.setTooltip(new Tooltip("Remove " + name));
        remove.setOnAction(new RemoveAttachmentHandler(name));
        FocusSupport.install(remove, "Remove attachment " + name);
        chip.getChildren().add(label);
        chip.getChildren().add(remove);
        return chip;
    }

    class RemoveAttachmentHandler implements EventHandler<ActionEvent> {
        final String name;

        RemoveAttachmentHandler(String value) {
            this.name = value;
        }

        public void handle(ActionEvent event) {
            composer.setText(removeAttachmentMarker(composer.getText(), this.name));
            composer.requestFocus();
        }
    }

    class ComposerTextListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            rebuildAttachmentChips();
        }
    }
}
