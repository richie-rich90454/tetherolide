package com.tetherolide.ui.library;

import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.List;

/** The knowledge editor rail: entry fields, create/edit mode and the save flow. */
final class LibraryEditor {

    /** Library services the editor form acts through. */
    interface Host {
        void submit(String activity, LibraryBackground.Work work);

        void resetAndRefresh();

        void showError(String message);

        void showSuccess(String message);

        void focusAfterEditorClose();

        Window ownerWindow();
    }

    private final AppState state;
    private final Host host;
    private final VBox rail = new VBox(12);
    private final TextField titleField = new TextField();
    private final ComboBox<String> sourceField = new ComboBox<String>();
    private final TextField tagsField = new TextField();
    private final TextArea contentField = new TextArea();
    private final Button saveButton = new Button("Save");
    private final Button clearButton = new Button("Cancel");
    private Label editorTitle;
    private Label editorError;
    private String baselineTitle = "";
    private String baselineSource = "";
    private String baselineTags = "";
    private String baselineContent = "";
    private KnowledgeItem editingItem;
    private boolean editing;

    LibraryEditor(AppState state, Host host) {
        this.state = state;
        this.host = host;
        configureFields();
        buildRail();
    }

    VBox rail() {
        return rail;
    }

    private boolean compact;

    /** Narrows the rail to a full-width column when the workspace is stacked. */
    void setCompact(boolean value) {
        if (compact == value) {
            return;
        }
        compact = value;
        rail.setMinWidth(value ? 0 : 280);
        rail.setPrefWidth(value ? 0 : 320);
        rail.setMaxWidth(value ? Double.MAX_VALUE : 360);
    }

    boolean isVisible() {
        return rail.isVisible();
    }

    void openNew() {
        open(false, null);
    }

    void edit(KnowledgeItem item) {
        if (!close()) {
            return;
        }
        titleField.setText(item.getTitle());
        sourceField.setValue(item.getSourceType());
        sourceField.getEditor().setText(item.getSourceType());
        contentField.setText(item.getText());
        tagsField.setText(LibraryText.joinTags(item.getTags()));
        open(true, item);
    }

    /** Closes the editor, asking before unsaved text is discarded. False when kept open. */
    boolean close() {
        if (!rail.isVisible()) {
            return true;
        }
        if (hasUnsavedChanges() && !confirmDiscard()) {
            return false;
        }
        clearForm();
        return true;
    }

    void clearForm() {
        editing = false;
        editingItem = null;
        resetFields();
        saveButton.setText("Save");
        if (editorTitle != null) {
            editorTitle.setText("Add knowledge");
        }
        setError("");
        // Focus must leave the rail before it is hidden, or keyboard users lose it.
        if (focusInsideRail()) {
            host.focusAfterEditorClose();
        }
        rail.setVisible(false);
        rail.setManaged(false);
    }

    private boolean focusInsideRail() {
        if (rail.getScene() == null) {
            return false;
        }
        Node focus = rail.getScene().getFocusOwner();
        while (focus != null) {
            if (focus == rail) {
                return true;
            }
            focus = focus.getParent();
        }
        return false;
    }

    void save() {
        String title = titleField.getText() == null ? "" : titleField.getText().trim();
        String text = contentField.getText() == null ? "" : contentField.getText().trim();
        if (title.length() == 0 && text.length() == 0) {
            setError("Add a title or some content before saving.");
            host.showError("Add a title or some content before saving.");
            return;
        }
        final String itemTitle = title;
        final String itemText = text;
        String rawSource = sourceText();
        final String source = rawSource.length() == 0 ? "text" : rawSource;
        final List<String> tags = LibraryText.parseTags(tagsField.getText());
        final KnowledgeItem editItem = editing ? editingItem : null;
        host.submit("Saving knowledge entry...", new LibraryBackground.Work() {
            public void run() {
                if (editItem == null) {
                    state.getKnowledge().add(itemTitle, source, "", itemText, tags);
                } else {
                    editItem.setTitle(itemTitle);
                    editItem.setSourceType(source);
                    editItem.setText(itemText);
                    editItem.setTags(tags);
                    state.getKnowledge().update(editItem);
                }
                Platform.runLater(new Runnable() {
                    public void run() {
                        clearForm();
                        host.resetAndRefresh();
                        host.showSuccess(editItem == null
                            ? "Knowledge entry saved." : "Knowledge entry updated.");
                    }
                });
            }
        });
    }

    private void configureFields() {
        titleField.setPromptText("A concise title");
        titleField.setAccessibleText("Knowledge entry title");
        sourceField.setEditable(true);
        sourceField.setAccessibleText("Knowledge entry source");
        sourceField.getItems().setAll("text", "notes", "article", "book", "conversation",
            "markdown", "import");
        sourceField.setPromptText("e.g. book, article, notes");
        sourceField.getEditor().setPromptText("e.g. book, article, notes");
        contentField.setPromptText("Write your knowledge here...");
        contentField.setAccessibleText("Knowledge entry content");
        contentField.setWrapText(true);
        contentField.setPrefRowCount(4);
        tagsField.setPromptText("Add tags, separated by commas");
        tagsField.setAccessibleText("Knowledge entry tags");
        saveButton.getStyleClass().add("primary-button");
        saveButton.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                save();
            }
        });
        clearButton.getStyleClass().add("ghost-button");
        clearButton.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                close();
            }
        });
        FocusSupport.install(saveButton, "Save the knowledge entry");
        FocusSupport.install(clearButton, "Cancel editing");
    }

    private void buildRail() {
        editorTitle = new Label("Add knowledge");
        editorTitle.getStyleClass().add("section-heading");
        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("ghost-button");
        closeButton.setOnAction(new EventHandler<ActionEvent>() {
            public void handle(ActionEvent event) {
                close();
            }
        });
        HBox heading = new HBox(8, editorTitle, Ui.spacer(), closeButton);
        heading.setAlignment(Pos.CENTER_LEFT);

        editorError = new Label("");
        editorError.getStyleClass().addAll("label-muted", "status-error");
        editorError.setWrapText(true);
        editorError.setVisible(false);
        editorError.setManaged(false);

        VBox titleRow = field("Title", titleField, false);
        VBox sourceRow = field("Source", sourceField, false);
        VBox tagsRow = field("Tags", tagsField, false);
        VBox contentRow = field("Content", contentField, true);
        contentField.setPrefRowCount(12);
        contentField.setMinHeight(140);

        HBox actions = new HBox(8, Ui.spacer(), clearButton, saveButton);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox panel = new VBox(10, heading, titleRow, sourceRow, tagsRow, contentRow,
            editorError, actions);
        panel.getStyleClass().addAll("card", "library-rail-card", "library-form");
        rail.getChildren().setAll(panel);
        VBox.setVgrow(panel, Priority.ALWAYS);
        rail.setPrefWidth(320);
        rail.setMinWidth(280);
        rail.setMaxWidth(360);
        rail.setVisible(false);
        rail.setManaged(false);
    }

    private VBox field(String text, Node control, boolean grow) {
        Label label = new Label(text);
        label.getStyleClass().add("library-field-label");
        label.setLabelFor(control);
        VBox row = new VBox(3, label, control);
        if (grow) {
            VBox.setVgrow(control, Priority.ALWAYS);
            VBox.setVgrow(row, Priority.ALWAYS);
        }
        return row;
    }

    private void open(boolean edit, KnowledgeItem item) {
        if (!edit) {
            resetFields();
        }
        editing = edit;
        editingItem = item;
        editorTitle.setText(edit ? "Edit knowledge" : "Add knowledge");
        saveButton.setText(edit ? "Save changes" : "Save");
        setError("");
        captureBaseline();
        rail.setVisible(true);
        rail.setManaged(true);
        if (edit) {
            contentField.requestFocus();
        } else {
            titleField.requestFocus();
        }
    }

    private boolean hasUnsavedChanges() {
        return !LibraryText.sameText(baselineTitle, titleField.getText())
            || !LibraryText.sameText(baselineSource, sourceText())
            || !LibraryText.sameText(baselineTags, tagsField.getText())
            || !LibraryText.sameText(baselineContent, contentField.getText());
    }

    private void captureBaseline() {
        baselineTitle = titleField.getText() == null ? "" : titleField.getText();
        baselineSource = sourceText();
        baselineTags = tagsField.getText() == null ? "" : tagsField.getText();
        baselineContent = contentField.getText() == null ? "" : contentField.getText();
    }

    private boolean confirmDiscard() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Discard changes");
        confirm.setHeaderText("Discard the unsaved knowledge changes?");
        confirm.setContentText("The editor closes and the entry keeps its saved text.");
        confirm.initOwner(host.ownerWindow());
        ThemeManager.install(confirm, state);
        return confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void setError(String message) {
        if (editorError == null) {
            return;
        }
        boolean visible = message != null && message.length() > 0;
        editorError.setText(visible ? message : "");
        editorError.setVisible(visible);
        editorError.setManaged(visible);
    }

    private String sourceText() {
        String value = sourceField.getEditor().getText();
        return value == null ? "" : value.trim();
    }

    private void resetFields() {
        titleField.clear();
        sourceField.setValue(null);
        sourceField.getEditor().clear();
        contentField.clear();
        tagsField.clear();
    }
}
