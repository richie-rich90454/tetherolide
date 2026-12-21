package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.KeyboardGuide;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.permissions.PermissionsSection;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.update.UpdateService;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Local settings. Changes never require a cloud account or telemetry. */
public class SettingsView {

    private final VBox root = new VBox();
    private final ScrollPane contentScroll = new ScrollPane();
    private final List<SettingsGroup> groups = new ArrayList<SettingsGroup>();
    private final AppState state;
    private final CheckBox lightTheme = new CheckBox();
    private final CheckBox systemTheme = new CheckBox();
    private final CheckBox fallback = new CheckBox();
    private final PermissionsSection permissionsSection;
    private final HarnessSettings harness;
    private final TokenizerSettings tokenizer;
    private final UpdateSettings updates;
    private final RetentionSettings retention;
    private final SettingsNavigator navigator;

    public SettingsView(AppState stateValue) {
        this.state = stateValue;
        SettingsTaskQueue queue = new SettingsTaskQueue("settings", 4);
        this.harness = new HarnessSettings(stateValue, queue);
        this.tokenizer = new TokenizerSettings(stateValue, queue);
        this.updates = new UpdateSettings(stateValue, new SettingsTaskQueue("updates", 2));
        this.retention = new RetentionSettings(stateValue, queue);
        this.permissionsSection = new PermissionsSection(stateValue);
        this.fallback.setSelected(stateValue.getProviders().isFallbackEnabled());
        this.fallback.setOnAction(new FallbackHandler());
        buildGroups();
        this.navigator = new SettingsNavigator(groups, contentScroll);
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
        layout.getChildren().add(navigator.navNode());
        layout.getChildren().add(content());
        VBox.setVgrow(layout, Priority.ALWAYS);
        inner.getChildren().add(layout);
        VBox.setVgrow(inner, Priority.ALWAYS);
        root.getChildren().add(inner);
        return root;
    }

    private ScrollPane content() {
        VBox box = new VBox();
        box.getStyleClass().add("settings-content");
        box.getChildren().add(navigator.searchRow());
        for (int index = 0; index < groups.size(); index++) {
            box.getChildren().add(groups.get(index).container());
        }
        contentScroll.getStyleClass().add("settings-content-scroll");
        contentScroll.setFitToWidth(true);
        contentScroll.setContent(box);
        contentScroll.setAccessibleText("Settings content");
        HBox.setHgrow(contentScroll, Priority.ALWAYS);
        return contentScroll;
    }

    /** Builds every group once; the navigator then filters their rows in place. */
    private void buildGroups() {
        appearanceGroup();
        routingGroup();
        harnessGroup();
        tokenizationGroup();
        updatesGroup();
        retentionGroup();
        permissionsGroup();
        privacyGroup();
    }

    private void appearanceGroup() {
        SettingsGroup appearance = group("Appearance", "Theme changes apply immediately.");
        SettingsRows rows = new SettingsRows(appearance);
        ThemeManager.bind(lightTheme, state);
        lightTheme.setText("Use light theme");
        lightTheme.setAccessibleText("Use light theme");
        rows.check(lightTheme, "Switch the workspace to the light palette.",
            "theme palette dark light");
        ThemeManager.bindSystemFollow(systemTheme, state);
        systemTheme.setText("Follow the operating system theme");
        systemTheme.setAccessibleText("Follow the operating system theme");
        rows.check(systemTheme, "Re-resolved at startup; an explicit choice overrides it.",
            "theme system operating system");
        rows.block(KeyboardGuide.build(), "keyboard shortcuts keys");
    }

    private void routingGroup() {
        SettingsGroup routing = group("Model routing",
            "Control how unavailable models are handled.");
        SettingsRows rows = new SettingsRows(routing);
        fallback.setText("");
        fallback.setAccessibleText("Allow transparent model fallback");
        rows.toggle(fieldLabel("Allow transparent model fallback", fallback),
            "Allow transparent model fallback",
            "An unavailable model may be replaced by a discovered alternative. "
                + "The substitution is disclosed, never hidden.",
            fallback, "fallback model routing");
    }

    private void harnessGroup() {
        SettingsGroup harnesses = group("Harnesses",
            "Paths and URLs are stored locally; restart to register a change.");
        SettingsRows rows = new SettingsRows(harnesses);
        TextField codexField = harness.codexField();
        TextField openCodeField = harness.openCodeField();
        TextField claudeField = harness.claudeField();
        TextField acpField = harness.acpField();
        rows.field(fieldLabel("Codex executable", codexField), "Codex executable",
            "Path to the Codex executable.", codexField, "codex harness executable");
        rows.field(fieldLabel("OpenCode URL", openCodeField), "OpenCode URL",
            "OpenCode server URL.", openCodeField, "opencode harness url");
        rows.field(fieldLabel("Claude Code executable", claudeField), "Claude Code executable",
            "Path to the Claude Code executable.", claudeField, "claude harness executable");
        rows.field(fieldLabel("ACP executable", acpField), "ACP executable",
            "Path to the ACP executable.", acpField, "acp harness executable");
        rows.action(harness.saveButton(), harness.saveStatus(), "harness save");
        rows.note(harness.harnessError());
        rows.note("Harness changes are read at startup; restart to register them.",
            "harness restart");
    }

    private void tokenizationGroup() {
        SettingsGroup tokenization = group("Tokenization",
            "An optional local tokenizer.json makes token counts exact for its family.");
        SettingsRows rows = new SettingsRows(tokenization);
        TextField tokenizerPathField = tokenizer.pathField();
        TextField tokenizerFamilyField = tokenizer.familyField();
        rows.field(fieldLabel("Local tokenizer.json path", tokenizerPathField),
            "Local tokenizer.json path", "Leave empty to disable the local tokenizer.",
            tokenizerPathField, "tokenizer path file");
        rows.field(fieldLabel("Model family key", tokenizerFamilyField), "Model family key",
            "Empty applies the tokenizer to every family.", tokenizerFamilyField,
            "tokenizer family model");
        rows.action(tokenizer.saveButton(), tokenizer.status(), "tokenizer save");
        rows.note("Counts are exact only when the file's normalizer and pre-tokenizer are "
            + "fully supported; otherwise they stay marked as estimates.", "tokenizer estimate");
    }

    private void updatesGroup() {
        SettingsGroup updatesGroup = group("Updates",
            "A check reads only the manifest; nothing is downloaded or installed.");
        SettingsRows rows = new SettingsRows(updatesGroup);
        TextField updateUrlField = updates.urlField();
        HBox updateUrlRow = new HBox();
        updateUrlRow.getStyleClass().add("settings-inline-actions");
        updateUrlRow.getChildren().add(updateUrlField);
        updateUrlRow.getChildren().add(updates.saveUrlButton());
        HBox.setHgrow(updateUrlField, Priority.ALWAYS);
        rows.field(fieldLabel("Manifest URL", updateUrlField), "Manifest URL",
            "Blank disables update checks.", updateUrlRow, "update manifest url");
        rows.note(updates.urlStatus());
        rows.note(updates.versionLabel());
        rows.action(updates.checkButton(), updates.result(), "update check version");
        rows.note("If a newer release is listed, download and install it yourself "
            + "from the published link.", "update download install");
    }

    private void retentionGroup() {
        SettingsGroup retentionGroup = group("Retention",
            "Nothing is deleted until you confirm the exact count.");
        SettingsRows rows = new SettingsRows(retentionGroup);
        ComboBox<String> retentionAge = retention.ageBox();
        retentionAge.getStyleClass().add("settings-retention-age");
        rows.field(fieldLabel("Delete data older than", retentionAge),
            "Delete data older than", "Conversations, agent history, crash reports "
                + "and backups.", retentionAge, "retention age delete");
        CheckBox retentionPinned = retention.pinnedBox();
        retentionPinned.setText("");
        retentionPinned.setAccessibleText("Also delete pinned conversations");
        rows.toggle(fieldLabel("Also delete pinned conversations", retentionPinned),
            "Also delete pinned conversations", "Pinned items are kept unless included.",
            retentionPinned, "retention pinned");
        rows.action(retention.dryRunButton(), retention.applyButton(), retention.status(),
            "retention dry run apply");
        rows.note("Active agent runs and the newest backup are never deleted. "
            + "Apply first counts, then asks for confirmation.", "retention confirm");
    }

    private void permissionsGroup() {
        SettingsGroup permissions = group("Permissions",
            "Review active rules, add or remove your own, and inspect recent decisions.");
        new SettingsRows(permissions).block(permissionsSection.node(),
            "permission rule audit allow deny ask");
    }

    private void privacyGroup() {
        SettingsGroup privacy = group("Privacy",
            "No mandatory cloud backend and no telemetry.");
        SettingsRows rows = new SettingsRows(privacy);
        rows.path("Data directory", state.getDataDirectory().toString(),
            "data directory path");
        rows.path("Workspace", state.getWorkspace().toString(), "workspace path");
        rows.note("Conversations, settings and credentials stay on this device.",
            "local device");
        rows.note("Credentials are encrypted at rest and API keys are never displayed "
            + "after entry.", "credentials encryption api keys");
        rows.note("Requests leave this device only when you send them to a configured "
            + "provider.", "provider network request");
    }

    private SettingsGroup group(String name, String hint) {
        SettingsGroup created = SettingsGroup.create(name, hint);
        groups.add(created);
        return created;
    }

    /** Field caption that is programmatically tied to its control. */
    static Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
    }

    private final class FallbackHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            state.getProviders().setFallbackEnabled(fallback.isSelected());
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
        // why: every harness value passed its own check.
        return null;
    }

    static String validateUrl(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty URL is allowed and disables the harness.
            return null;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "must start with http:// or https://";
        }
        if (trimmed.indexOf(' ') >= 0) {
            return "must not contain spaces";
        }
        // why: the URL has an accepted scheme and no spaces.
        return null;
    }

    static String validateExecutable(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty executable is allowed and disables the harness.
            return null;
        }
        String trimmed = value.trim();
        if (!new File(trimmed).exists()) {
            return "does not exist: " + trimmed;
        }
        // why: the executable path exists.
        return null;
    }
}
