package com.tetherolide.ui.permissions;

import com.tetherolide.app.AppState;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRule;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Callback;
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
    private final TableView<PermissionRule> ruleTable =
        new TableView<PermissionRule>();
    private final TableView<String> auditTable = new TableView<String>();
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
    private final Button removeButton = Ui.button("Remove selected", "subtle-button",
            new RemoveRuleHandler());
    private final Button resetButton = Ui.button("Reset to defaults", "danger-button",
            new ResetRulesHandler());
    private final Button addButton = Ui.button("Add rule", "primary-button",
            new AddRuleHandler());
    private final Button refreshAuditButton = Ui.button("Refresh", "subtle-button",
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
        this.effectBox.setAccessibleText("Effect");
        this.ruleStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.formStatus.setAccessibleRole(AccessibleRole.TEXT);
        configureRuleTable();
        configureAuditTable();
        this.ruleTable.getSelectionModel().selectedItemProperty().addListener(
                new SelectionListener());
        submit(new LoadRulesTask());
    }

    public VBox node() {
        if (content != null) {
            return content;
        }
        VBox box = new VBox();
        box.getStyleClass().add("permissions-section");
        Label hint = new Label("Built-in rules protect credentials, outside-workspace paths "
            + "and untrusted MCP tools and cannot be removed. User rules apply immediately "
            + "and are stored in settings; they are reloaded at startup.");
        hint.getStyleClass().add("permission-hint");
        hint.setWrapText(true);
        box.getChildren().add(hint);

        HBox ruleHeader = new HBox();
        ruleHeader.getStyleClass().add("permission-header");
        Label rulesTitle = new Label("Rules");
        rulesTitle.getStyleClass().add("section-heading");
        ruleHeader.getChildren().add(rulesTitle);
        ruleHeader.getChildren().add(Ui.spacer());
        ruleHeader.getChildren().add(removeButton);
        ruleHeader.getChildren().add(resetButton);
        box.getChildren().add(ruleHeader);
        box.getChildren().add(ruleTable);
        box.getChildren().add(ruleStatus);

        Label addTitle = new Label("Add a rule");
        addTitle.getStyleClass().add("section-heading");
        box.getChildren().add(addTitle);
        box.getChildren().add(addForm());

        HBox auditHeader = new HBox();
        auditHeader.getStyleClass().add("permission-header");
        Label auditTitle = new Label("Recent permission decisions");
        auditTitle.getStyleClass().add("section-heading");
        auditHeader.getChildren().add(auditTitle);
        auditHeader.getChildren().add(Ui.spacer());
        auditHeader.getChildren().add(refreshAuditButton);
        box.getChildren().add(auditHeader);
        box.getChildren().add(auditTable);

        content = box;
        refreshAudit();
        updateRemoveButton();
        return content;
    }

    private void configureRuleTable() {
        ruleTable.getStyleClass().add("permission-table");
        ruleTable.setAccessibleText("Permission rules");
        ruleTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ruleTable.setPlaceholder(new Label("No permission rules are loaded."));
        TableColumn<PermissionRule, String> effect =
            new TableColumn<PermissionRule, String>("Effect");
        effect.setCellValueFactory(new RuleValue("effect"));
        effect.setMinWidth(70);
        TableColumn<PermissionRule, String> tool =
            new TableColumn<PermissionRule, String>("Tool");
        tool.setCellValueFactory(new RuleValue("tool"));
        tool.setMinWidth(90);
        TableColumn<PermissionRule, String> operation =
            new TableColumn<PermissionRule, String>("Operation");
        operation.setCellValueFactory(new RuleValue("operation"));
        operation.setMinWidth(90);
        TableColumn<PermissionRule, String> scope =
            new TableColumn<PermissionRule, String>("Scope");
        scope.setCellValueFactory(new RuleValue("scope"));
        scope.setMinWidth(160);
        TableColumn<PermissionRule, String> priority =
            new TableColumn<PermissionRule, String>("Priority");
        priority.setCellValueFactory(new RuleValue("priority"));
        priority.setMinWidth(70);
        TableColumn<PermissionRule, String> origin =
            new TableColumn<PermissionRule, String>("Origin");
        origin.setCellValueFactory(new RuleValue("origin"));
        origin.setMinWidth(80);
        ruleTable.getColumns().add(effect);
        ruleTable.getColumns().add(tool);
        ruleTable.getColumns().add(operation);
        ruleTable.getColumns().add(scope);
        ruleTable.getColumns().add(priority);
        ruleTable.getColumns().add(origin);
    }

    private void configureAuditTable() {
        auditTable.getStyleClass().add("audit-table");
        auditTable.setAccessibleText("Recent permission decisions");
        auditTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        auditTable.setPlaceholder(new Label("No permission decisions recorded yet."));
        TableColumn<String, String> decision = new TableColumn<String, String>("Decision");
        decision.setCellValueFactory(new AuditValue());
        auditTable.getColumns().add(decision);
    }

    private GridPane addForm() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("permission-form");
        ColumnConstraints left = new ColumnConstraints();
        left.setPercentWidth(50);
        left.setHgrow(Priority.ALWAYS);
        ColumnConstraints right = new ColumnConstraints();
        right.setPercentWidth(50);
        right.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().add(left);
        grid.getColumnConstraints().add(right);
        addCell(grid, 0, 0, "Effect", effectBox);
        addCell(grid, 1, 0, "Tool", toolField);
        addCell(grid, 0, 1, "Operation", operationField);
        addCell(grid, 1, 1, "Path pattern", pathField);
        addCell(grid, 0, 2, "Command pattern", commandField);
        addCell(grid, 1, 2, "File type", fileTypeField);
        addCell(grid, 0, 3, "MCP server", mcpServerField);
        addCell(grid, 1, 3, "MCP tool", mcpToolField);
        addCell(grid, 0, 4, "Workspace", workspaceField);
        addCell(grid, 1, 4, "Project", projectField);
        addCell(grid, 0, 5, "Priority", priorityField);
        VBox actionCell = new VBox();
        actionCell.getStyleClass().add("permission-form-actions");
        actionCell.getChildren().add(addButton);
        grid.add(actionCell, 1, 5);
        grid.add(formStatus, 0, 6, 2, 1);
        return grid;
    }

    private void addCell(GridPane grid, int column, int row, String caption, Node field) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-caption");
        label.setLabelFor(field);
        VBox cell = new VBox();
        cell.getStyleClass().add("permission-form-cell");
        cell.getChildren().add(label);
        cell.getChildren().add(field);
        grid.add(cell, column, row);
    }

    private void refreshRules() {
        shownRules = engine.getActiveRules();
        ruleTable.getItems().setAll(shownRules);
    }

    private void refreshAudit() {
        auditTable.getItems().clear();
        List<String> entries = engine.recentAudit(MAX_AUDIT_SHOWN);
        for (int index = 0; index < entries.size(); index++) {
            auditTable.getItems().add(RuleDisplay.auditLine(entries.get(index)));
        }
    }

    private PermissionRule selectedRule() {
        return ruleTable.getSelectionModel().getSelectedItem();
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
        rule.setTool(RuleForm.pattern(toolField.getText()));
        rule.setOperation(RuleForm.pattern(operationField.getText()));
        rule.setPathPattern(RuleForm.pattern(pathField.getText()));
        rule.setCommandPattern(RuleForm.pattern(commandField.getText()));
        rule.setFileType(RuleForm.pattern(fileTypeField.getText()));
        rule.setMcpServer(RuleForm.pattern(mcpServerField.getText()));
        rule.setMcpTool(RuleForm.pattern(mcpToolField.getText()));
        rule.setWorkspace(RuleForm.pattern(workspaceField.getText()));
        rule.setProject(RuleForm.pattern(projectField.getText()));
        return rule;
    }

    private Window ownerWindow() {
        if (ruleTable.getScene() == null) {
            // why: a view that is not attached to a window has no owner for its dialog.
            return null;
        }
        return ruleTable.getScene().getWindow();
    }

    private boolean confirm(String title, String header, String body) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(body);
        alert.initOwner(ownerWindow());
        ThemeManager.install(alert, state);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == ButtonType.OK;
    }

    /** Announces a form error and points accessibility help at the field that caused it. */
    private void showFormError(String message, Node field) {
        Ui.setStatusError(formStatus, message);
        formStatus.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        effectBox.setAccessibleHelp(null);
        priorityField.setAccessibleHelp(null);
        pathField.setAccessibleHelp(null);
        toolField.setAccessibleHelp(null);
        if (field != null) {
            field.setAccessibleHelp(message);
        }
    }

    private Node fieldForRuleProblem(String problem) {
        if (problem == null) {
            // why: no problem means there is no field to point at.
            return null;
        }
        if (problem.indexOf("Priority") >= 0) {
            return priorityField;
        }
        if (problem.indexOf("Path") >= 0 || problem.indexOf("credential") >= 0) {
            return pathField;
        }
        if (problem.indexOf("effect") >= 0) {
            return effectBox;
        }
        if (problem.indexOf("at least one") >= 0) {
            return toolField;
        }
        // why: the problem text names no known field; show it without field help.
        return null;
    }

    private class RuleValue implements Callback<TableColumn.CellDataFeatures<PermissionRule,
            String>, ObservableValue<String>> {

        private final String field;

        RuleValue(String fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<PermissionRule, String> data) {
            PermissionRule rule = data.getValue();
            if (rule == null) {
                return new ReadOnlyStringWrapper("");
            }
            String value;
            if ("effect".equals(this.field)) {
                value = rule.getEffect() == null ? "ASK" : rule.getEffect().name();
            } else if ("tool".equals(this.field)) {
                value = display(rule.getTool());
            } else if ("operation".equals(this.field)) {
                value = display(rule.getOperation());
            } else if ("scope".equals(this.field)) {
                value = RuleDisplay.scope(rule);
            } else if ("priority".equals(this.field)) {
                value = String.valueOf(rule.getPriority());
            } else if ("origin".equals(this.field)) {
                value = engine.isBuiltInRule(rule) ? "Built-in" : "User";
            } else {
                value = "";
            }
            return new ReadOnlyStringWrapper(value);
        }

        private String display(String text) {
            return text == null || text.length() == 0 ? "*" : text;
        }
    }

    private class AuditValue implements Callback<TableColumn.CellDataFeatures<String, String>,
            ObservableValue<String>> {

        public ObservableValue<String> call(TableColumn.CellDataFeatures<String, String> data) {
            return new ReadOnlyStringWrapper(data.getValue());
        }
    }

    private class SelectionListener implements ChangeListener<PermissionRule> {

        public void changed(ObservableValue<? extends PermissionRule> source,
                PermissionRule oldValue, PermissionRule newValue) {
            updateRemoveButton();
        }
    }

    private class AddRuleHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String priorityProblem = RuleForm.validatePriority(priorityField.getText());
            if (priorityProblem != null) {
                showFormError(priorityProblem, priorityField);
                return;
            }
            PermissionRule rule = draft();
            rule.setPriority(RuleForm.parsePriority(priorityField.getText()));
            String problem = engine.validateRule(rule);
            if (problem != null) {
                showFormError(problem, fieldForRuleProblem(problem));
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
