package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.accessibility.KeyboardGuide;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.permissions.PermissionsSection;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.storage.RetentionService;
import com.tetherolide.update.UpdateCheckResult;
import com.tetherolide.update.UpdateService;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Local settings. Changes never require a cloud account or telemetry. */
public class SettingsView {

    private static final String CODEX_KEY = "harness.codex.executable";
    private static final String OPEN_CODE_KEY = "harness.opencode.url";
    private static final String CLAUDE_KEY = "harness.claude.executable";
    private static final String ACP_KEY = "harness.acp.executable";
    private static final String[] RETENTION_LABELS = {"30 days", "90 days", "365 days", "Never"};
    private static final int[] RETENTION_DAYS = {30, 90, 365, 0};
    private static final String[] CATEGORY_NAMES = {"Appearance", "Model routing",
        "Harnesses", "Tokenization", "Updates", "Retention", "Permissions", "Privacy"};

    private final VBox root = new VBox();
    private final ScrollPane contentScroll = new ScrollPane();
    private final TextField searchField = new TextField();
    private final ListView<String> categoryList = new ListView<String>();
    private final List<SettingsGroup> groups = new ArrayList<SettingsGroup>();
    private final AppState state;
    private final CheckBox lightTheme = new CheckBox();
    private final CheckBox systemTheme = new CheckBox();
    private final CheckBox fallback = new CheckBox();
    private final TextField codexField = new TextField();
    private final TextField openCodeField = new TextField();
    private final TextField claudeField = new TextField();
    private final TextField acpField = new TextField();
    private final TextField tokenizerPathField = new TextField();
    private final TextField tokenizerFamilyField = new TextField();
    private final Label tokenizerStatus = Ui.status("No local tokenizer configured.");
    private final Button saveTokenizerButton = Ui.button("Save tokenizer settings",
        "subtle-button", new SaveTokenizerHandler());
    private final Label saveStatus = Ui.status("No changes pending.");
    private final Label harnessError = Ui.status("");
    private final Button saveButton = Ui.button("Save harness settings", "primary-button",
        new SaveHarnessHandler());
    private final PermissionsSection permissionsSection;
    private final TextField updateUrlField = new TextField();
    private final Label updateUrlStatus = Ui.status("No update manifest URL is configured.");
    private final Label updateVersionLabel = Ui.muted("");
    private final Label updateResult = Ui.status("No update check has run.");
    private final Button saveUpdateUrlButton = Ui.button("Save update URL", "primary-button",
        new SaveUpdateUrlHandler());
    private final Button checkUpdatesButton = Ui.button("Check now", "subtle-button",
        new CheckUpdatesHandler());
    private final ComboBox<String> retentionAge = new ComboBox<String>();
    private final CheckBox retentionPinned =
        new CheckBox();
    private final Label retentionStatus = Ui.status("Retention has not run yet.");
    private final Button retentionDryRunButton = Ui.button("Dry run", "subtle-button",
        new DryRunRetentionHandler());
    private final Button retentionApplyButton = Ui.button("Apply retention", "danger-button",
        new ApplyRetentionHandler());
    private final UiProgress uiProgress = new UiProgress();
    private final RetentionService retention;
    // A bounded queue keeps repeated saves from accumulating database writes.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("settings"), new ThreadPoolExecutor.AbortPolicy());
    // A separate pool so a slow manifest check never blocks a settings save.
    private final ThreadPoolExecutor updateBackground = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(2),
        new UiThreadFactory("updates"), new ThreadPoolExecutor.AbortPolicy());

    public SettingsView(AppState stateValue) {
        this.state = stateValue;
        this.permissionsSection = new PermissionsSection(stateValue);
        this.retention = new RetentionService(stateValue.getDatabase(),
            stateValue.getSettings(), stateValue.getDataDirectory());
        for (int index = 0; index < RETENTION_LABELS.length; index++) {
            this.retentionAge.getItems().add(RETENTION_LABELS[index]);
        }
        this.retentionAge.setValue(RETENTION_LABELS[RETENTION_LABELS.length - 1]);
        ThemeManager.bind(lightTheme, state);
        ThemeManager.bindSystemFollow(systemTheme, state);
        fallback.setSelected(state.getProviders().isFallbackEnabled());
        fallback.setOnAction(new FallbackHandler());
        codexField.getStyleClass().add("text-field");
        openCodeField.getStyleClass().add("text-field");
        claudeField.getStyleClass().add("text-field");
        acpField.getStyleClass().add("text-field");
        codexField.setPromptText("Path to the Codex executable");
        openCodeField.setPromptText("OpenCode server URL");
        claudeField.setPromptText("Path to the Claude Code executable");
        acpField.setPromptText("Path to the ACP executable");
        tokenizerPathField.getStyleClass().add("text-field");
        tokenizerFamilyField.getStyleClass().add("text-field");
        tokenizerPathField.setPromptText("Path to tokenizer.json (optional)");
        tokenizerFamilyField.setPromptText("Model family key (optional; empty means all)");
        tokenizerPathField.setText(state.getSettings().get("tokenizer.local.path", ""));
        tokenizerFamilyField.setText(state.getSettings().get("tokenizer.local.family", ""));
        updateUrlField.getStyleClass().add("text-field");
        updateUrlField.setPromptText("https://example.com/update-manifest.txt");
        updateVersionLabel.setText("Current version: "
            + state.getUpdates().getCurrentVersion());
        FocusSupport.install(saveButton, "Save harness settings");
        FocusSupport.install(checkUpdatesButton, "Check for updates");
        submit(new LoadHarnessTask());
        submit(new LoadUpdateUrlTask());
        submit(new LoadRetentionTask());
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.getChildren().add(new PageHeader("Settings",
            "Search preferences, configure optional harnesses, and review local data storage.",
            null));
        HBox layout = new HBox();
        layout.getStyleClass().add("settings-layout");
        layout.getChildren().add(navigation());
        layout.getChildren().add(content());
        VBox.setVgrow(layout, Priority.ALWAYS);
        inner.getChildren().add(layout);
        VBox.setVgrow(inner, Priority.ALWAYS);
        root.getChildren().add(inner);
        return root;
    }

    private VBox navigation() {
        VBox nav = new VBox();
        nav.getStyleClass().add("settings-nav");
        Label caption = new Label("Categories");
        caption.getStyleClass().add("section-label");
        categoryList.getStyleClass().add("settings-category-list");
        categoryList.setAccessibleText("Settings categories");
        for (int index = 0; index < CATEGORY_NAMES.length; index++) {
            categoryList.getItems().add(CATEGORY_NAMES[index]);
        }
        categoryList.getSelectionModel().select(0);
        categoryList.getSelectionModel().selectedItemProperty().addListener(
            new CategoryListener());
        VBox.setVgrow(categoryList, Priority.ALWAYS);
        nav.getChildren().add(caption);
        nav.getChildren().add(categoryList);
        return nav;
    }

    private ScrollPane content() {
        VBox box = new VBox();
        box.getStyleClass().add("settings-content");
        HBox searchRow = new HBox();
        searchRow.getStyleClass().add("settings-search-row");
        searchField.getStyleClass().add("search-field");
        searchField.getStyleClass().add("settings-search");
        searchField.setPromptText("Search settings");
        searchField.setAccessibleText("Search settings by label or keyword");
        searchField.textProperty().addListener(new SearchListener());
        searchRow.getChildren().add(searchField);
        box.getChildren().add(searchRow);
        buildGroups(box);
        applySearch();
        contentScroll.getStyleClass().add("settings-content-scroll");
        contentScroll.setFitToWidth(true);
        contentScroll.setContent(box);
        contentScroll.setAccessibleText("Settings content");
        HBox.setHgrow(contentScroll, Priority.ALWAYS);
        return contentScroll;
    }

    private void buildGroups(VBox box) {
        SettingsGroup appearance = group("Appearance",
            "Theme changes apply immediately.");
        lightTheme.setText("");
        lightTheme.setAccessibleText("Use light theme");
        addRow(appearance, fieldLabel("Use light theme", lightTheme),
            "Use light theme", "Switch the workspace to the light palette.",
            lightTheme, "settings-row-toggle", "theme palette dark light");
        systemTheme.setText("");
        systemTheme.setAccessibleText("Follow the operating system theme");
        addRow(appearance, fieldLabel("Follow the operating system theme", systemTheme),
            "Follow the operating system theme",
            "Re-resolved at startup; an explicit choice overrides it.",
            systemTheme, "settings-row-toggle", "theme system operating system");
        addBlock(appearance, KeyboardGuide.build(), "keyboard shortcuts keys");

        SettingsGroup routing = group("Model routing",
            "Control how unavailable models are handled.");
        fallback.setText("");
        fallback.setAccessibleText("Allow transparent model fallback");
        addRow(routing, fieldLabel("Allow transparent model fallback", fallback),
            "Allow transparent model fallback",
            "An unavailable model may be replaced by a discovered alternative. "
                + "The substitution is disclosed, never hidden.",
            fallback, "settings-row-toggle", "fallback model routing");

        SettingsGroup harnesses = group("Harnesses",
            "Paths and URLs are stored locally; restart to register a change.");
        addFieldRow(harnesses, fieldLabel("Codex executable", codexField),
            "Codex executable", "Path to the Codex executable.", codexField,
            "codex harness executable");
        addFieldRow(harnesses, fieldLabel("OpenCode URL", openCodeField),
            "OpenCode URL", "OpenCode server URL.", openCodeField,
            "opencode harness url");
        addFieldRow(harnesses, fieldLabel("Claude Code executable", claudeField),
            "Claude Code executable", "Path to the Claude Code executable.", claudeField,
            "claude harness executable");
        addFieldRow(harnesses, fieldLabel("ACP executable", acpField),
            "ACP executable", "Path to the ACP executable.", acpField,
            "acp harness executable");
        addActionRow(harnesses, saveButton, saveStatus, "harness save");
        addNote(harnesses, harnessError);
        addNote(harnesses, "Harness changes are read at startup; restart to register them.",
            "harness restart");

        SettingsGroup tokenization = group("Tokenization",
            "An optional local tokenizer.json makes token counts exact for its family.");
        addFieldRow(tokenization, fieldLabel("Local tokenizer.json path", tokenizerPathField),
            "Local tokenizer.json path", "Leave empty to disable the local tokenizer.",
            tokenizerPathField, "tokenizer path file");
        addFieldRow(tokenization, fieldLabel("Model family key", tokenizerFamilyField),
            "Model family key", "Empty applies the tokenizer to every family.",
            tokenizerFamilyField, "tokenizer family model");
        addActionRow(tokenization, saveTokenizerButton, tokenizerStatus, "tokenizer save");
        addNote(tokenization, "Counts are exact only when the file's normalizer and "
            + "pre-tokenizer are fully supported; otherwise they stay marked as estimates.",
            "tokenizer estimate");

        SettingsGroup updates = group("Updates",
            "A check reads only the manifest; nothing is downloaded or installed.");
        HBox updateUrlRow = new HBox();
        updateUrlRow.getStyleClass().add("settings-inline-actions");
        updateUrlRow.getChildren().add(updateUrlField);
        updateUrlRow.getChildren().add(saveUpdateUrlButton);
        HBox.setHgrow(updateUrlField, Priority.ALWAYS);
        addRow(updates, fieldLabel("Manifest URL", updateUrlField), "Manifest URL",
            "Blank disables update checks.", updateUrlRow, "settings-row-field",
            "update manifest url");
        addNote(updates, updateUrlStatus);
        addNote(updates, updateVersionLabel);
        addActionRow(updates, checkUpdatesButton, updateResult, "update check version");
        addNote(updates, "If a newer release is listed, download and install it yourself "
            + "from the published link.", "update download install");

        SettingsGroup retention = group("Retention",
            "Nothing is deleted until you confirm the exact count.");
        retentionAge.getStyleClass().add("settings-retention-age");
        addRow(retention, fieldLabel("Delete data older than", retentionAge),
            "Delete data older than", "Conversations, agent history, crash reports "
                + "and backups.", retentionAge, "settings-row-field", "retention age delete");
        retentionPinned.setText("");
        retentionPinned.setAccessibleText("Also delete pinned conversations");
        addRow(retention, fieldLabel("Also delete pinned conversations", retentionPinned),
            "Also delete pinned conversations", "Pinned items are kept unless included.",
            retentionPinned, "settings-row-toggle", "retention pinned");
        addActionRow(retention, retentionDryRunButton, retentionApplyButton, retentionStatus,
            "retention dry run apply");
        addNote(retention, "Active agent runs and the newest backup are never deleted. "
            + "Apply first counts, then asks for confirmation.", "retention confirm");

        SettingsGroup permissions = group("Permissions",
            "Review active rules, add or remove your own, and inspect recent decisions.");
        addBlock(permissions, permissionsSection.node(), "permission rule audit allow deny ask");

        SettingsGroup privacy = group("Privacy",
            "No mandatory cloud backend and no telemetry.");
        addPathRow(privacy, "Data directory", state.getDataDirectory().toString(),
            "data directory path");
        addPathRow(privacy, "Workspace", state.getWorkspace().toString(),
            "workspace path");
        addNote(privacy, "Conversations, settings and credentials stay on this device.",
            "local device");
        addNote(privacy, "Credentials are encrypted at rest and API keys are never "
            + "displayed after entry.", "credentials encryption api keys");
        addNote(privacy, "Requests leave this device only when you send them to a "
            + "configured provider.", "provider network request");
    }

    private SettingsGroup group(String name, String hint) {
        VBox container = new VBox();
        container.getStyleClass().add("settings-group");
        Label title = new Label(name);
        title.getStyleClass().add("settings-group-title");
        Label description = new Label(hint);
        description.getStyleClass().add("settings-group-hint");
        description.setWrapText(true);
        VBox rowsBox = new VBox();
        rowsBox.getStyleClass().add("settings-rows");
        container.getChildren().add(title);
        container.getChildren().add(description);
        container.getChildren().add(rowsBox);
        SettingsGroup settingsGroup = new SettingsGroup(name, container, rowsBox);
        groups.add(settingsGroup);
        return settingsGroup;
    }

    /** Field caption that is programmatically tied to its control. */
    static Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
    }

    private void addFieldRow(SettingsGroup group, Node labelNode, String labelText,
                             String description, Region control, String keywords) {
        addRow(group, labelNode, labelText, description, control,
            "settings-row-field", keywords);
    }

    private void addRow(SettingsGroup group, Node labelNode, String labelText,
                        String description, Node control, String controlStyle,
                        String keywords) {
        HBox row = new HBox();
        row.getStyleClass().add("settings-row");
        row.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox();
        text.getStyleClass().add("settings-row-text");
        if (!labelNode.getStyleClass().contains("settings-row-label")) {
            labelNode.getStyleClass().add("settings-row-label");
        }
        text.getChildren().add(labelNode);
        if (description != null && description.length() > 0) {
            Label hint = new Label(description);
            hint.getStyleClass().add("settings-row-description");
            hint.setWrapText(true);
            text.getChildren().add(hint);
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        row.getChildren().add(text);
        if (control != null) {
            control.getStyleClass().add(controlStyle);
            row.getChildren().add(control);
        }
        group.rows().getChildren().add(row);
        group.items().add(new PreferenceRow(row, group.name() + " " + labelText + " "
            + (description == null ? "" : description) + " " + keywords));
    }

    private void addActionRow(SettingsGroup group, Button first, Label status,
                              String keywords) {
        HBox actions = new HBox();
        actions.getStyleClass().add("settings-inline-actions");
        actions.getChildren().add(first);
        actions.getChildren().add(status);
        HBox.setHgrow(status, Priority.ALWAYS);
        addBlock(group, actions, keywords);
    }

    private void addActionRow(SettingsGroup group, Button first, Button second, Label status,
                              String keywords) {
        HBox actions = new HBox();
        actions.getStyleClass().add("settings-inline-actions");
        actions.getChildren().add(first);
        actions.getChildren().add(second);
        actions.getChildren().add(status);
        HBox.setHgrow(status, Priority.ALWAYS);
        addBlock(group, actions, keywords);
    }

    private void addNote(SettingsGroup group, Label status) {
        status.getStyleClass().add("settings-note");
        addBlock(group, status, "status");
    }

    private void addNote(SettingsGroup group, String text, String keywords) {
        Label note = new Label(text);
        note.getStyleClass().add("settings-note");
        note.getStyleClass().add("label-muted");
        note.setWrapText(true);
        group.rows().getChildren().add(note);
        group.items().add(new PreferenceRow(note, group.name() + " " + text + " " + keywords));
    }

    private void addPathRow(SettingsGroup group, String labelText, String path,
                            String keywords) {
        TextField field = new TextField(path);
        field.setEditable(false);
        field.getStyleClass().add("text-field");
        field.getStyleClass().add("settings-path");
        field.setAccessibleText(labelText + ": " + path);
        addFieldRow(group, fieldLabel(labelText, field), labelText,
            "Read-only; select and copy the full path.", field, keywords);
    }

    private void addBlock(SettingsGroup group, Node node, String keywords) {
        group.rows().getChildren().add(node);
        group.items().add(new PreferenceRow(node, group.name() + " " + keywords));
    }

    private void applySearch() {
        String query = searchField.getText();
        boolean searching = SettingsSearch.isActive(query);
        String selected = categoryList.getSelectionModel().getSelectedItem();
        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            SettingsGroup group = groups.get(groupIndex);
            boolean groupVisible = false;
            for (int rowIndex = 0; rowIndex < group.items().size(); rowIndex++) {
                PreferenceRow row = group.items().get(rowIndex);
                boolean matches = SettingsSearch.matches(query, row.haystack());
                boolean show = matches && (searching || group.name().equals(selected));
                row.node().setVisible(show);
                row.node().setManaged(show);
                if (show) {
                    groupVisible = true;
                }
            }
            group.container().setVisible(groupVisible);
            group.container().setManaged(groupVisible);
        }
    }

    private class CategoryListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            contentScroll.setVvalue(0);
            applySearch();
        }
    }

    private class SearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            applySearch();
        }
    }

    private static final class SettingsGroup {
        private final String name;
        private final VBox container;
        private final VBox rows;
        private final List<PreferenceRow> items = new ArrayList<PreferenceRow>();

        SettingsGroup(String nameValue, VBox containerValue, VBox rowsValue) {
            this.name = nameValue;
            this.container = containerValue;
            this.rows = rowsValue;
        }

        String name() {
            return name;
        }

        VBox container() {
            return container;
        }

        VBox rows() {
            return rows;
        }

        List<PreferenceRow> items() {
            return items;
        }
    }

    private static final class PreferenceRow {
        private final Node node;
        private final String haystack;

        PreferenceRow(Node nodeValue, String haystackValue) {
            this.node = nodeValue;
            this.haystack = haystackValue;
        }

        Node node() {
            return node;
        }

        String haystack() {
            return haystack;
        }
    }

    private boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(saveStatus, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    private Window ownerWindow() {
        if (root.getScene() == null) {
            return null;
        }
        return root.getScene().getWindow();
    }

    private class FallbackHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            state.getProviders().setFallbackEnabled(fallback.isSelected());
        }
    }

    private class SaveHarnessHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String codex = codexField.getText();
            String openCode = openCodeField.getText();
            String claude = claudeField.getText();
            String acp = acpField.getText();
            String problem = validateHarness(codex, openCode, claude, acp);
            if (problem != null) {
                markField(codexField, validateExecutable(codex) != null);
                markField(openCodeField, validateUrl(openCode) != null);
                markField(claudeField, validateExecutable(claude) != null);
                markField(acpField, validateExecutable(acp) != null);
                Ui.setStatusError(harnessError, problem);
                Ui.setStatusError(saveStatus, "Fix the highlighted harness values.");
                return;
            }
            markField(codexField, false);
            markField(openCodeField, false);
            markField(claudeField, false);
            markField(acpField, false);
            harnessError.setText("");
            saveButton.setDisable(true);
            Ui.setStatus(saveStatus, "Saving...");
            if (!submit(new SaveHarnessTask(codex, openCode, claude, acp))) {
                saveButton.setDisable(false);
            }
        }
    }

    private void markField(TextField field, boolean invalid) {
        if (invalid) {
            if (!field.getStyleClass().contains("field-error")) {
                field.getStyleClass().add("field-error");
            }
        } else {
            field.getStyleClass().remove("field-error");
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private class LoadHarnessTask implements Runnable {
        public void run() {
            try {
                String codex = state.getSettings().get(CODEX_KEY, "");
                String openCode = state.getSettings().get(OPEN_CODE_KEY, "");
                String claude = state.getSettings().get(CLAUDE_KEY, "");
                String acp = state.getSettings().get(ACP_KEY, "");
                Platform.runLater(new HarnessLoaded(codex, openCode, claude, acp));
            } catch (Exception error) {
                Platform.runLater(new HarnessFailed("Could not load harness settings: "
                    + error.getMessage()));
            }
        }
    }

    private class HarnessLoaded implements Runnable {
        private final String codex;
        private final String openCode;
        private final String claude;
        private final String acp;

        HarnessLoaded(String codexValue, String openCodeValue, String claudeValue,
                      String acpValue) {
            this.codex = codexValue;
            this.openCode = openCodeValue;
            this.claude = claudeValue;
            this.acp = acpValue;
        }

        public void run() {
            codexField.setText(this.codex);
            openCodeField.setText(this.openCode);
            claudeField.setText(this.claude);
            acpField.setText(this.acp);
        }
    }

    private class SaveHarnessTask implements Runnable {
        private final String codex;
        private final String openCode;
        private final String claude;
        private final String acp;

        SaveHarnessTask(String codexValue, String openCodeValue, String claudeValue,
                        String acpValue) {
            this.codex = codexValue;
            this.openCode = openCodeValue;
            this.claude = claudeValue;
            this.acp = acpValue;
        }

        public void run() {
            try {
                state.getSettings().put(CODEX_KEY, this.codex);
                state.getSettings().put(OPEN_CODE_KEY, this.openCode);
                state.getSettings().put(CLAUDE_KEY, this.claude);
                state.getSettings().put(ACP_KEY, this.acp);
                Platform.runLater(new HarnessSaved(null));
            } catch (Exception error) {
                Platform.runLater(new HarnessSaved(error.getMessage()));
            }
        }
    }

    private class HarnessSaved implements Runnable {
        private final String error;

        HarnessSaved(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            saveButton.setDisable(false);
            if (error == null) {
                Ui.setStatusSuccess(saveStatus, "Saved. Restart to apply changes.");
            } else {
                Ui.setStatusError(saveStatus, "Could not save: " + error);
            }
        }
    }

    private class HarnessFailed implements Runnable {
        private final String error;

        HarnessFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(saveStatus, this.error);
        }
    }

    private class SaveUpdateUrlHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String value = updateUrlField.getText().trim();
            String problem = validateUpdateUrl(value);
            if (problem != null) {
                markField(updateUrlField, true);
                Ui.setStatusError(updateUrlStatus, "Update manifest URL " + problem + ".");
                return;
            }
            markField(updateUrlField, false);
            saveUpdateUrlButton.setDisable(true);
            Ui.setStatus(updateUrlStatus, "Saving...");
            if (!submit(new SaveUpdateUrlTask(value))) {
                saveUpdateUrlButton.setDisable(false);
            }
        }
    }

    private class CheckUpdatesHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            checkUpdatesButton.setDisable(true);
            Ui.setStatus(updateResult, "Checking the release manifest...");
            try {
                updateBackground.execute(new CheckUpdatesTask());
            } catch (RejectedExecutionException error) {
                checkUpdatesButton.setDisable(false);
                Ui.setStatusError(updateResult,
                    "A check is already pending; try again shortly.");
            }
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private class LoadUpdateUrlTask implements Runnable {
        public void run() {
            try {
                String url = state.getUpdates().getManifestUrl();
                Platform.runLater(new UpdateUrlLoaded(url, null));
            } catch (Exception error) {
                Platform.runLater(new UpdateUrlLoaded("",
                    "Could not load the update URL: " + error.getMessage()));
            }
        }
    }

    private class UpdateUrlLoaded implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlLoaded(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            updateUrlField.setText(this.url);
            if (this.error != null) {
                Ui.setStatusError(updateUrlStatus, this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatus(updateUrlStatus, "No update manifest URL is configured.");
            } else {
                Ui.setStatus(updateUrlStatus, "Configured URL: " + this.url);
            }
        }
    }

    private class SaveUpdateUrlTask implements Runnable {
        private final String url;

        SaveUpdateUrlTask(String urlValue) {
            this.url = urlValue;
        }

        public void run() {
            try {
                state.getSettings().put(UpdateService.MANIFEST_URL_KEY, this.url);
                Platform.runLater(new UpdateUrlSaved(this.url, null));
            } catch (Exception error) {
                Platform.runLater(new UpdateUrlSaved(this.url, error.getMessage()));
            }
        }
    }

    private class UpdateUrlSaved implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlSaved(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            saveUpdateUrlButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(updateUrlStatus, "Could not save: " + this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatusSuccess(updateUrlStatus,
                    "Cleared. Update checks are now disabled.");
            } else {
                Ui.setStatusSuccess(updateUrlStatus, "Configured URL: " + this.url);
            }
        }
    }

    // The network call and manifest parsing run here, never on the JavaFX thread.
    private class CheckUpdatesTask implements Runnable {
        public void run() {
            UpdateCheckResult result;
            try {
                result = state.getUpdates().check();
            } catch (RuntimeException error) {
                result = UpdateCheckResult.unavailable(
                    state.getUpdates().getCurrentVersion(),
                    "Update check failed: " + error.getMessage());
            }
            Platform.runLater(new UpdateCheckFinished(result));
        }
    }

    private class UpdateCheckFinished implements Runnable {
        private final UpdateCheckResult result;

        UpdateCheckFinished(UpdateCheckResult resultValue) {
            this.result = resultValue;
        }

        public void run() {
            checkUpdatesButton.setDisable(false);
            UpdateCheckResult.Status status = this.result.getStatus();
            if (status == UpdateCheckResult.Status.AVAILABLE
                    || status == UpdateCheckResult.Status.UP_TO_DATE) {
                Ui.setStatusSuccess(updateResult, this.result.getMessage());
            } else if (status == UpdateCheckResult.Status.UNAVAILABLE) {
                Ui.setStatusError(updateResult, this.result.getMessage());
            } else {
                Ui.setStatus(updateResult, this.result.getMessage());
            }
        }
    }

    private interface RetentionResultHandler {
        void onFinished(RetentionService.Report report, String error);
    }

    private int selectedRetentionDays() {
        int index = retentionAge.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= RETENTION_DAYS.length) {
            return 0;
        }
        return RETENTION_DAYS[index];
    }

    private static String labelForRetentionDays(int days) {
        for (int index = 0; index < RETENTION_DAYS.length; index++) {
            if (RETENTION_DAYS[index] == days) {
                return RETENTION_LABELS[index];
            }
        }
        return RETENTION_LABELS[RETENTION_LABELS.length - 1];
    }

    private void startRetention(boolean dryRunValue, RetentionResultHandler next) {
        int ageDays = selectedRetentionDays();
        boolean pinned = retentionPinned.isSelected();
        retentionDryRunButton.setDisable(true);
        retentionApplyButton.setDisable(true);
        Ui.setStatus(retentionStatus,
            dryRunValue ? "Counting what would be deleted..." : "Deleting...");
        if (!submit(new RetentionTask(dryRunValue, ageDays, pinned, next))) {
            retentionDryRunButton.setDisable(false);
            retentionApplyButton.setDisable(false);
        }
    }

    private class DryRunRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            startRetention(true, new RetentionFinished("Dry run"));
        }
    }

    private class ApplyRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            startRetention(true, new ConfirmRetention());
        }
    }

    private class RetentionTask implements Runnable {
        private final boolean dryRunValue;
        private final int ageDays;
        private final boolean pinned;
        private final RetentionResultHandler next;

        RetentionTask(boolean dryRun, int ageDaysValue, boolean includePinnedValue,
                      RetentionResultHandler nextHandler) {
            this.dryRunValue = dryRun;
            this.ageDays = ageDaysValue;
            this.pinned = includePinnedValue;
            this.next = nextHandler;
        }

        public void run() {
            RetentionService.Report report = null;
            String error = null;
            try {
                if (!this.dryRunValue) {
                    retention.saveSettings(this.ageDays, this.pinned);
                }
                if (this.dryRunValue) {
                    report = retention.dryRun(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                } else {
                    report = retention.apply(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new RetentionDelivery(this.next, report, error));
        }
    }

    private class RetentionDelivery implements Runnable {
        private final RetentionResultHandler next;
        private final RetentionService.Report report;
        private final String error;

        RetentionDelivery(RetentionResultHandler nextHandler, RetentionService.Report reportValue,
                          String errorValue) {
            this.next = nextHandler;
            this.report = reportValue;
            this.error = errorValue;
        }

        public void run() {
            retentionDryRunButton.setDisable(false);
            retentionApplyButton.setDisable(false);
            this.next.onFinished(this.report, this.error);
        }
    }

    private class RetentionFinished implements RetentionResultHandler {
        private final String label;

        RetentionFinished(String labelValue) {
            this.label = labelValue;
        }

        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(retentionStatus, this.label + " failed: " + error);
            } else if (report.isDryRun()) {
                Ui.setStatus(retentionStatus, report.describe());
            } else {
                Ui.setStatusSuccess(retentionStatus, report.describe());
            }
        }
    }

    private class ConfirmRetention implements RetentionResultHandler {
        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(retentionStatus, "Counting failed: " + error);
                return;
            }
            if (report.totalDatabaseRows() == 0 && report.getCrashReports() == 0
                    && report.getBackups() == 0) {
                Ui.setStatus(retentionStatus, report.describe());
                return;
            }
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Delete old local data?");
            alert.setHeaderText("This cannot be undone.");
            alert.setContentText(report.describe() + "\n\nDelete this data now?");
            Window owner = ownerWindow();
            if (owner != null) {
                alert.initOwner(owner);
            }
            ThemeManager.install(alert, state);
            ButtonType answer = alert.showAndWait().orElse(ButtonType.CANCEL);
            if (answer == ButtonType.OK) {
                startRetention(false, new RetentionFinished("Apply retention"));
            } else {
                Ui.setStatus(retentionStatus, "Nothing was deleted.");
            }
        }
    }

    private class LoadRetentionTask implements Runnable {
        public void run() {
            try {
                int age = retention.ageDays();
                boolean pinned = retention.includePinned();
                Platform.runLater(new RetentionSettingsLoaded(age, pinned));
            } catch (RuntimeException error) {
                Platform.runLater(new RetentionLoadFailed(error.getMessage()));
            }
        }
    }

    private class RetentionSettingsLoaded implements Runnable {
        private final int ageDays;
        private final boolean pinned;

        RetentionSettingsLoaded(int ageDaysValue, boolean pinnedValue) {
            this.ageDays = ageDaysValue;
            this.pinned = pinnedValue;
        }

        public void run() {
            retentionAge.setValue(labelForRetentionDays(this.ageDays));
            retentionPinned.setSelected(this.pinned);
        }
    }

    private class RetentionLoadFailed implements Runnable {
        private final String error;

        RetentionLoadFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(retentionStatus,
                "Could not load retention settings: " + this.error);
        }
    }

    private class UiProgress implements RetentionService.Progress {
        public void update(String phase, int completed, int total) {
            Platform.runLater(new ProgressUpdate(phase, completed, total));
        }
    }

    private class SaveTokenizerHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            String path = tokenizerPathField.getText() == null
                ? "" : tokenizerPathField.getText().trim();
            String family = tokenizerFamilyField.getText() == null
                ? "" : tokenizerFamilyField.getText().trim();
            saveTokenizerButton.setDisable(true);
            Ui.setStatus(tokenizerStatus, "Saving tokenizer settings...");
            if (!submit(new SaveTokenizerTask(path, family))) {
                saveTokenizerButton.setDisable(false);
            }
        }
    }

    private class SaveTokenizerTask implements Runnable {

        private final String path;
        private final String family;

        SaveTokenizerTask(String pathValue, String familyValue) {
            this.path = pathValue;
            this.family = familyValue;
        }

        public void run() {
            try {
                state.getSettings().put("tokenizer.local.path", this.path);
                state.getSettings().put("tokenizer.local.family", this.family);
                Platform.runLater(new TokenizerSaved(
                    "Saved. Restart to load the tokenizer.", null));
            } catch (RuntimeException error) {
                Platform.runLater(new TokenizerSaved(null, error.getMessage()));
            }
        }
    }

    private class TokenizerSaved implements Runnable {

        private final String message;
        private final String error;

        TokenizerSaved(String messageValue, String errorValue) {
            this.message = messageValue;
            this.error = errorValue;
        }

        public void run() {
            saveTokenizerButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(tokenizerStatus, "Could not save: " + this.error);
            } else {
                Ui.setStatusSuccess(tokenizerStatus, this.message);
            }
        }
    }

    private class ProgressUpdate implements Runnable {
        private final String phase;
        private final int completed;
        private final int total;

        ProgressUpdate(String phaseValue, int completedValue, int totalValue) {
            this.phase = phaseValue;
            this.completed = completedValue;
            this.total = totalValue;
        }

        public void run() {
            Ui.setStatus(retentionStatus,
                this.phase + ": " + this.completed + " of " + this.total);
        }
    }

    /** Manifest URL rules shared with the update service; blank clears the setting. */
    static String validateUpdateUrl(String value) {
        return UpdateService.validateManifestUrl(value);
    }

    /** Returns the first validation problem, or null when every harness value is usable. */
    static String validateHarness(String codex, String openCode, String claude, String acp) {
        if (validateUrl(openCode) != null) {
            return "OpenCode URL " + validateUrl(openCode);
        }
        if (validateExecutable(codex) != null) {
            return "Codex executable " + validateExecutable(codex);
        }
        if (validateExecutable(claude) != null) {
            return "Claude Code executable " + validateExecutable(claude);
        }
        if (validateExecutable(acp) != null) {
            return "ACP executable " + validateExecutable(acp);
        }
        // why: the harness settings are valid.
        return null;
    }

    static String validateUrl(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty URL is allowed.
            return null;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "must start with http:// or https://";
        }
        if (trimmed.indexOf(' ') >= 0) {
            return "must not contain spaces";
        }
        // why: the URL is valid.
        return null;
    }

    static String validateExecutable(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty executable is allowed.
            return null;
        }
        String trimmed = value.trim();
        if (!new File(trimmed).exists()) {
            return "does not exist: " + trimmed;
        }
        // why: the executable exists.
        return null;
    }
}
