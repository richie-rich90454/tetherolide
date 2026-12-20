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
import javafx.scene.layout.FlowPane;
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

abstract class ChatPanels extends ChatAttachments {

    void configureContextPanels() {
        contextButton.getStyleClass().addAll("ghost-button", "chat-header-button");
        contextButton.setOnAction(new ToggleContextHandler());
        FocusSupport.install(contextButton, "Show the last context snapshot");
        instructionButton.getStyleClass().addAll("ghost-button", "chat-header-button");
        instructionButton.setOnAction(new ToggleInstructionHandler());
        FocusSupport.install(instructionButton, "Edit the system instruction");
        contextPanel.getStyleClass().add("context-panel");
        contextPanel.setVisible(false);
        contextPanel.setManaged(false);
        instructionPanel.getStyleClass().add("instruction-panel");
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
        instructionActions.getStyleClass().add("instruction-actions");
        instructionActions.setAlignment(Pos.CENTER_LEFT);
        Label instructionLabel = new Label("System instruction");
        instructionLabel.getStyleClass().add("chat-field-label");
        instructionLabel.setLabelFor(systemInstructionField);
        instructionPanel.getChildren().add(instructionLabel);
        instructionPanel.getChildren().add(systemInstructionField);
        instructionPanel.getChildren().add(instructionActions);
    }

    class ToggleContextHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            boolean show = !contextPanel.isVisible();
            contextPanel.setVisible(show);
            contextPanel.setManaged(show);
            if (show) {
                renderContextPanel();
            }
        }
    }

    class ToggleInstructionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            boolean show = !instructionPanel.isVisible();
            instructionPanel.setVisible(show);
            instructionPanel.setManaged(show);
            if (show) {
                systemInstructionField.requestFocus();
            }
        }
    }

    void renderContextPanel() {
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
    class UpdateContextReport implements Runnable {
        final ContextReport report;

        UpdateContextReport(ContextReport value) {
            this.report = value;
        }

        public void run() {
            if (contextPanel.isVisible()) {
                renderContextPanel();
            }
        }
    }

    class PopulateSystemInstruction implements Runnable {
        final String value;

        PopulateSystemInstruction(String value) {
            this.value = value == null ? "" : value;
        }

        public void run() {
            appliedSystemInstruction = this.value;
            systemInstructionField.setText(this.value);
        }
    }

    class SaveInstructionHandler implements EventHandler<ActionEvent> {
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

    class SaveSystemInstructionTask implements Runnable {
        final String value;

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

    class SystemInstructionSaved implements Runnable {
        final String value;
        final String error;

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
    class PopulatePresets implements Runnable {
        final List<PromptPreset> presets;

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

    class SavePresetTask implements Runnable {
        final PromptPreset preset;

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

    class PopulateTemplates implements Runnable {
        final List<PromptTemplates.PromptTemplate> templates;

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

    class TemplateSelectionListener implements ChangeListener<Number> {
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

    class SaveTemplateHandler implements EventHandler<ActionEvent> {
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

    class SaveTemplateTask implements Runnable {
        final PromptTemplates.PromptTemplate template;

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

    class DeleteTemplateHandler implements EventHandler<ActionEvent> {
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

    class DeleteTemplateTask implements Runnable {
        final String name;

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

    class PresetSelectionListener implements ChangeListener<Number> {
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

    class DeletePresetHandler implements EventHandler<ActionEvent> {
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

    class DeletePresetTask implements Runnable {
        final String name;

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

    class SavePresetHandler implements EventHandler<ActionEvent> {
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


    VBox buildComposerBar() {
        Button attach = new Button("", AppIcons.create("attach"));
        attach.getStyleClass().addAll("ghost-button", "composer-icon-button");
        attach.setTooltip(new Tooltip("Attach a file"));
        attach.setOnAction(new AttachHandler());
        FocusSupport.install(attach, "Attach a file");

        accountBox.getStyleClass().add("composer-select");
        accountBox.setTooltip(new Tooltip("Provider account for this message"));
        modelBox.getStyleClass().add("composer-select");
        modelBox.setTooltip(new Tooltip("Model for this message"));

        HBox primary = new HBox(8);
        primary.getStyleClass().add("composer-primary");
        primary.setAlignment(Pos.CENTER_LEFT);
        primary.getChildren().add(accountBox);
        primary.getChildren().add(modelBox);
        primary.getChildren().add(workspaceTools);
        primary.getChildren().add(Ui.spacer());
        streamingLabel.getStyleClass().add("composer-streaming");
        primary.getChildren().add(streamingLabel);
        primary.getChildren().add(usageLabel);
        primary.getChildren().add(stopButton);
        primary.getChildren().add(sendButton);

        presetBox.getStyleClass().add("composer-select");
        presetBox.setTooltip(new Tooltip("Apply a saved prompt preset"));
        templateBox.getStyleClass().add("composer-select");
        templateBox.setTooltip(new Tooltip("Apply an instruction and prompt template"));
        configureComposerOption(savePresetButton, "Save prompt preset",
            new SavePresetHandler());
        configureComposerOption(deletePresetButton, "Delete prompt preset",
            new DeletePresetHandler());
        configureComposerOption(saveTemplateButton, "Save prompt template",
            new SaveTemplateHandler());
        configureComposerOption(deleteTemplateButton, "Delete prompt template",
            new DeleteTemplateHandler());

        FlowPane toolbar = new FlowPane(6, 4);
        toolbar.getStyleClass().add("composer-toolbar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getChildren().add(attach);
        toolbar.getChildren().add(presetBox);
        toolbar.getChildren().add(savePresetButton);
        toolbar.getChildren().add(deletePresetButton);
        toolbar.getChildren().add(templateBox);
        toolbar.getChildren().add(saveTemplateButton);
        toolbar.getChildren().add(deleteTemplateButton);

        VBox bar = new VBox(6, primary, toolbar);
        bar.getStyleClass().add("composer-bar");
        return bar;
    }

    void configureComposerOption(Button button, String description,
                                 EventHandler<ActionEvent> handler) {
        button.getStyleClass().addAll("ghost-button", "composer-option-button");
        button.setTooltip(new Tooltip(description));
        button.setOnAction(handler);
        FocusSupport.install(button, description);
    }

    /** Rebuilds the composer chip row from the markers in the draft text. */
    void rebuildAttachmentChips() {
        composerAttachments.getChildren().clear();
        ArrayList<String> names = attachmentMarkerNames(composer.getText());
        for (int index = 0; index < names.size(); index++) {
            composerAttachments.getChildren().add(composerAttachmentChip(names.get(index)));
        }
        boolean any = names.size() > 0;
        composerAttachments.setVisible(any);
        composerAttachments.setManaged(any);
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
