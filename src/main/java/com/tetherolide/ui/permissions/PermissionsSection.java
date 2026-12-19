package com.tetherolide.ui.permissions;

import com.tetherolide.app.AppState;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRule;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Manage the permission rules and inspect recent decisions. */
public class PermissionsSection {

    private static final int MAX_AUDIT_SHOWN = 200;

    private final AppState state;
    private final DefaultPermissionEngine engine;
    private final ListView<String> ruleList = new ListView<String>();
    private final ListView<String> auditList = new ListView<String>();
    private final Label ruleStatus = Ui.status("");
    private final Label formStatus = Ui.status("");
    private final ComboBox<PermissionOutcome> effectBox = new ComboBox<PermissionOutcome>();
    private final TextField toolField = new TextField();
    private final TextField operationField = new TextField();
    private final TextField pathField = new TextField();
    private final TextField commandField = new TextField();
    private final TextField fileTypeField = new TextField();
    private final TextField mcpServerField = new TextField();
    private final TextField mcpToolField = new TextField();
    private final TextField workspaceField = new TextField();
    private final TextField projectField = new TextField();
    private final TextField priorityField = new TextField("0");
    private final Button removeButton = Ui.button("Remove selected", "secondary-button",
            new RemoveRuleHandler());
    private final Button resetButton = Ui.button("Reset to defaults", "secondary-button",
            new ResetRulesHandler());
    private final Button addButton = Ui.button("Add rule", "primary-button",
            new AddRuleHandler());
    private final Button refreshAuditButton = Ui.button("Refresh", "secondary-button",
            new RefreshAuditHandler());
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
            TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
            new UiThreadFactory("permissions"), new ThreadPoolExecutor.AbortPolicy());
    private List<PermissionRule> shownRules = new ArrayList<PermissionRule>();
    private VBox content;

    public PermissionsSection(AppState stateValue) {
        this.state = stateValue;
        this.engine = stateValue.getPermissions();
        this.effectBox.getItems().addAll(PermissionOutcome.ALLOW, PermissionOutcome.ASK,
                PermissionOutcome.DENY);
        this.effectBox.getSelectionModel().select(PermissionOutcome.ASK);
        this.ruleList.setPrefHeight(180);
        this.auditList.setPrefHeight(150);
        this.ruleList.getSelectionModel().selectedIndexProperty().addListener(
                new SelectionListener());
        submit(new LoadRulesTask());
    }

    public VBox node() {
        if (content != null) {
            return content;
        }
        VBox box = new VBox(10);
        box.getChildren().add(Ui.muted(
                "Built-in rules protect credentials, outside-workspace paths and untrusted "
                + "MCP tools and cannot be removed. User rules apply immediately and are "
                + "stored in settings; they are reloaded at startup."));
        box.getChildren().add(ruleList);
        HBox ruleActions = new HBox(8, removeButton, resetButton, ruleStatus);
        HBox.setHgrow(ruleStatus, Priority.ALWAYS);
        box.getChildren().add(ruleActions);
        box.getChildren().add(addForm());
        box.getChildren().add(new Label("Recent permission decisions"));
        box.getChildren().add(auditList);
        HBox auditActions = new HBox(8, refreshAuditButton);
        box.getChildren().add(auditActions);
        content = box;
        refreshAudit();
        updateRemoveButton();
        return content;
    }

    private GridPane addForm() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(6);
        addRow(grid, 0, "Effect", effectBox);
        addRow(grid, 1, "Tool", toolField);
        addRow(grid, 2, "Operation", operationField);
        addRow(grid, 3, "Path pattern", pathField);
        addRow(grid, 4, "Command pattern", commandField);
        addRow(grid, 5, "File type", fileTypeField);
        addRow(grid, 6, "MCP server", mcpServerField);
        addRow(grid, 7, "MCP tool", mcpToolField);
        addRow(grid, 8, "Workspace", workspaceField);
        addRow(grid, 9, "Project", projectField);
        addRow(grid, 10, "Priority", priorityField);
        grid.add(addButton, 1, 11);
        grid.add(formStatus, 1, 12);
        return grid;
    }

    private void addRow(GridPane grid, int row, String label, javafx.scene.Node field) {
        grid.add(new Label(label), 0, row);
        grid.add(field, 1, row);
        GridPane.setHgrow(field, Priority.ALWAYS);
    }

    private void refreshRules() {
        shownRules = engine.getActiveRules();
        ruleList.getItems().clear();
        for (int index = 0; index < shownRules.size(); index++) {
            ruleList.getItems().add(RuleDisplay.describe(shownRules.get(index)));
        }
    }

    private void refreshAudit() {
        auditList.getItems().clear();
        List<String> entries = engine.recentAudit(MAX_AUDIT_SHOWN);
        for (int index = 0; index < entries.size(); index++) {
            auditList.getItems().add(RuleDisplay.auditLine(entries.get(index)));
        }
    }

    private PermissionRule selectedRule() {
        int index = ruleList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= shownRules.size()) {
            // why: nothing valid is selected in the rule list.
            return null;
        }
        return shownRules.get(index);
    }

    private void updateRemoveButton() {
        PermissionRule selected = selectedRule();
        removeButton.setDisable(selected == null || engine.isBuiltInRule(selected));
    }

    private boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(ruleStatus, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    private void persistRules() throws Exception {
        String value = RulesPersistence.encodeRules(engine.getUserRules());
        state.getSettings().put(RulesPersistence.SETTINGS_KEY, value);
    }

    private PermissionRule draft() {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effectBox.getSelectionModel().getSelectedItem());
        rule.setTool(pattern(toolField));
        rule.setOperation(pattern(operationField));
        rule.setPathPattern(pattern(pathField));
        rule.setCommandPattern(pattern(commandField));
        rule.setFileType(pattern(fileTypeField));
        rule.setMcpServer(pattern(mcpServerField));
        rule.setMcpTool(pattern(mcpToolField));
        rule.setWorkspace(pattern(workspaceField));
        rule.setProject(pattern(projectField));
        return rule;
    }

    private String pattern(TextField field) {
        String text = field.getText() == null ? "" : field.getText().trim();
        return text.length() == 0 ? "*" : text;
    }

    private boolean confirm(String title, String header, String body) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(body);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == ButtonType.OK;
    }

    private class SelectionListener
            implements javafx.beans.value.ChangeListener<Number> {

        public void changed(javafx.beans.value.ObservableValue<? extends Number> source,
                Number oldValue, Number newValue) {
            updateRemoveButton();
        }
    }

    private class AddRuleHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int priority;
            try {
                priority = Integer.parseInt(priorityField.getText().trim());
            } catch (NumberFormatException error) {
                Ui.setStatusError(formStatus, "Priority must be a whole number.");
                return;
            }
            PermissionRule rule = draft();
            rule.setPriority(priority);
            String problem = engine.validateRule(rule);
            if (problem != null) {
                Ui.setStatusError(formStatus, problem);
                return;
            }
            if (!submit(new AddRuleTask(rule))) {
                return;
            }
            Ui.setStatus(formStatus, "Adding...");
        }
    }

    private class RemoveRuleHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            PermissionRule rule = selectedRule();
            if (rule == null) {
                Ui.setStatusError(ruleStatus, "Select a rule first.");
                return;
            }
            if (engine.isBuiltInRule(rule)) {
                Ui.setStatusError(ruleStatus, "Built-in rules cannot be removed.");
                return;
            }
            if (!confirm("Remove rule", "Remove this rule?",
                    RuleDisplay.describe(rule))) {
                return;
            }
            submit(new RemoveRuleTask(rule.getId()));
        }
    }

    private class ResetRulesHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (!confirm("Reset permissions", "Reset to built-in defaults?",
                    "Every user rule is removed.")) {
                return;
            }
            submit(new ResetRulesTask());
        }
    }

    private class RefreshAuditHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refreshAudit();
        }
    }

    private class LoadRulesTask implements Runnable {
        public void run() {
            List<PermissionRule> rules = new ArrayList<PermissionRule>();
            String error = null;
            try {
                String saved = state.getSettings().get(RulesPersistence.SETTINGS_KEY, "");
                rules = RulesPersistence.decodeRules(saved);
            } catch (Exception failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new RulesLoadedTask(rules, error));
        }
    }

    private class RulesLoadedTask implements Runnable {
        private final List<PermissionRule> rules;
        private final String error;

        RulesLoadedTask(List<PermissionRule> rulesValue, String errorValue) {
            this.rules = rulesValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                Ui.setStatusError(ruleStatus, "Could not load rules: " + this.error);
                return;
            }
            int kept = engine.replaceUserRules(this.rules);
            refreshRules();
            if (kept == 0) {
                Ui.setStatus(ruleStatus, "Using the built-in rules.");
            } else {
                Ui.setStatus(ruleStatus, "Loaded " + kept + " saved rule(s).");
            }
        }
    }

    private class AddRuleTask implements Runnable {
        private final PermissionRule rule;

        AddRuleTask(PermissionRule ruleValue) {
            this.rule = ruleValue;
        }

        public void run() {
            String problem = engine.addUserRule(this.rule);
            if (problem == null) {
                problem = save();
            }
            Platform.runLater(new RuleChangeFinishedTask(problem, "Rule added."));
        }
    }

    private class RemoveRuleTask implements Runnable {
        private final UUID id;

        RemoveRuleTask(UUID idValue) {
            this.id = idValue;
        }

        public void run() {
            String problem = engine.removeUserRule(this.id);
            if (problem == null) {
                problem = save();
            }
            Platform.runLater(new RuleChangeFinishedTask(problem, "Rule removed."));
        }
    }

    private class ResetRulesTask implements Runnable {
        public void run() {
            engine.resetToDefaults();
            String problem = save();
            Platform.runLater(new RuleChangeFinishedTask(problem,
                    "Reset to the built-in rules."));
        }
    }

    private String save() {
        try {
            persistRules();
            // why: null means the rules were saved without a problem.
            return null;
        } catch (Exception error) {
            return "Applied, but could not save: " + error.getMessage();
        }
    }

    private class RuleChangeFinishedTask implements Runnable {
        private final String problem;
        private final String message;

        RuleChangeFinishedTask(String problemValue, String messageValue) {
            this.problem = problemValue;
            this.message = messageValue;
        }

        public void run() {
            refreshRules();
            updateRemoveButton();
            if (this.problem == null) {
                Ui.setStatusSuccess(ruleStatus, this.message + " Applies immediately.");
            } else {
                Ui.setStatusError(ruleStatus, this.problem);
            }
        }
    }
}
