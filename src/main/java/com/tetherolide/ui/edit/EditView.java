package com.tetherolide.ui.edit;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentListener;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.Project;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.util.Callback;
import java.io.File;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Autonomous workbench for the independent native agent harness. */
public class EditView {

    private static final int MAX_EVENTS = 500;
    private static final int PROJECT_PAGE_SIZE = 100;
    private static final int APPROVAL_WAIT_SECONDS = 120;
    private static final double COMPACT_WIDTH = 900;

    private final AppState state;
    private final TextField workspace = new TextField();
    private final TextArea task = new TextArea();
    private final ComboBox<String> modelBox = new ComboBox<String>();
    private final ComboBox<Project> projectBox = new ComboBox<Project>();
    private final ObservableList<Project> projectItems = FXCollections.observableArrayList();
    private final TextField iterations = new TextField();
    private final TextField timeout = new TextField();
    private final TextField toolCalls = new TextField();
    private final ArrayList<ProviderAccount> modelAccounts = new ArrayList<ProviderAccount>();
    private final ObservableList<TimelineRow> eventItems = FXCollections.observableArrayList();
    private final ListView<TimelineRow> timeline = new ListView<TimelineRow>(eventItems);
    private final Label status = Ui.status("Idle");
    private final Label budgetError = Ui.status("");
    private final Label selectionLabel = Ui.muted("Project: none    Model: none");
    private final Label approvalToolLabel = Ui.muted("Tool awaiting approval: none");
    private final Label pendingText = Ui.muted("No operation is waiting for approval.");
    private final Label summaryState = Ui.muted("State: idle");
    private final Label summaryOutput = new Label("");
    private final EmptyState summaryPlaceholder = new EmptyState("edit", "No output yet",
        "Run a task to see the final state and response here.");
    private final Button allowButton = Ui.button("Allow once", "primary-button", new AllowHandler());
    private final Button denyButton = Ui.button("Deny", "danger-button", new DenyHandler());
    private final Button runButton = Ui.button("Run", "primary-button", new RunHandler());
    private final Button cancelButton = Ui.button("Cancel", "danger-button", new CancelHandler());
    private final WorkbenchApprovalHandler approvals = new WorkbenchApprovalHandler();
    private final SectionCard approvalCard;
    private VBox leftColumn;
    private VBox rightColumn;
    private SplitPane split;
    private volatile UUID runId;
    private UUID selectedProjectId;
    private boolean applyingProjectSelection;

    public EditView(AppState stateValue) {
        this.state = stateValue;
        workspace.setText(state.getWorkspace().toString());
        workspace.setAccessibleText("Workspace folder path");
        task.setPromptText("Describe the change...");
        task.setWrapText(true);
        task.setPrefRowCount(6);
        task.setAccessibleText("Task description for the agent");
        task.getStyleClass().add("task-input");
        iterations.getStyleClass().add("budget-field");
        iterations.setAccessibleText("Maximum iterations");
        timeout.getStyleClass().add("budget-field");
        timeout.setAccessibleText("Timeout in seconds");
        toolCalls.getStyleClass().add("budget-field");
        toolCalls.setAccessibleText("Maximum tool calls");
        AgentBudget defaults = new AgentBudget();
        iterations.setText(Integer.toString(defaults.getMaxIterations()));
        timeout.setText(Integer.toString(defaults.getTimeoutSeconds()));
        toolCalls.setText(Integer.toString(defaults.getMaxToolCalls()));
        status.getStyleClass().add("status-pill");
        status.setAccessibleRole(AccessibleRole.TEXT);
        budgetError.setAccessibleRole(AccessibleRole.TEXT);
        summaryState.setAccessibleRole(AccessibleRole.TEXT);
        summaryOutput.setAccessibleRole(AccessibleRole.TEXT);
        summaryOutput.setWrapText(true);
        timeline.getStyleClass().add("timeline");
        timeline.setAccessibleText("Agent event timeline");
        timeline.setCellFactory(new TimelineCellFactory());
        timeline.setPlaceholder(new EmptyState("agents", "No events yet",
            "Events from the native agent will appear here as it works."));
        approvalCard = createApprovalCard();
        setApprovalPending(false);
        projectBox.setPromptText("No project selected");
        modelBox.setPromptText("No model discovered");
        projectBox.setAccessibleText("Project");
        modelBox.setAccessibleText("Model");
        modelBox.getSelectionModel().selectedItemProperty().addListener(
            new ModelSelectionListener());
        FocusSupport.install(runButton, "Run the agent");
        FocusSupport.install(cancelButton, "Cancel the active run");
        FocusSupport.install(allowButton, "Allow the pending operation once");
        FocusSupport.install(denyButton, "Deny the pending operation");
        refreshModelsAsync();
        projectBox.setItems(projectItems);
        projectBox.getSelectionModel().selectedItemProperty().addListener(
            new ProjectSelectionListener());
        setRunning(false);
        updateSelectionLabel();
        reloadProjects();
    }

    public Parent root() {
        VBox page = new VBox(16);
        page.getStyleClass().add("page");
        page.setPadding(new Insets(20));
        page.getChildren().add(new PageHeader("Edit workbench",
            "Describe a change, set limits, and watch the native agent work step by step.", null));
        page.getChildren().add(createHeaderCard());

        leftColumn = new VBox(14);
        SectionCard taskCard = createTaskCard();
        VBox.setVgrow(taskCard, Priority.ALWAYS);
        leftColumn.getChildren().add(taskCard);

        rightColumn = new VBox(14);
        rightColumn.getChildren().add(approvalCard);
        SectionCard timelineCard = createTimelineCard();
        VBox.setVgrow(timelineCard, Priority.ALWAYS);
        rightColumn.getChildren().add(timelineCard);
        rightColumn.getChildren().add(createSummaryCard());

        split = new SplitPane();
        split.getItems().add(leftColumn);
        split.getItems().add(rightColumn);
        split.setDividerPositions(0.56);
        page.getChildren().add(split);

        ScrollPane scroller = new ScrollPane();
        scroller.getStyleClass().add("page");
        scroller.setFitToWidth(true);
        scroller.setContent(page);
        scroller.widthProperty().addListener(new WidthListener());
        applyOrientation(scroller.getWidth());
        return scroller;
    }

    private SectionCard createHeaderCard() {
        VBox body = new VBox(12);

        HBox projectBar = new HBox(8);
        projectBox.setMinWidth(160);
        HBox.setHgrow(projectBox, Priority.SOMETIMES);
        projectBar.getChildren().add(fieldLabel("Project", projectBox));
        projectBar.getChildren().add(projectBox);
        projectBar.getChildren().add(Ui.button("New", "ghost-button", new NewProjectHandler()));
        projectBar.getChildren().add(Ui.button("From workspace", "ghost-button",
            new NewFromWorkspaceHandler()));
        projectBar.getChildren().add(Ui.button("Rename", "ghost-button",
            new RenameProjectHandler()));
        projectBar.getChildren().add(Ui.button("Delete", "danger-button",
            new DeleteProjectHandler()));

        HBox workspaceBar = new HBox(8);
        workspaceBar.getStyleClass().add("workspace-bar");
        workspace.setMinWidth(0);
        HBox.setHgrow(workspace, Priority.ALWAYS);
        workspaceBar.getChildren().add(fieldLabel("Workspace", workspace));
        workspaceBar.getChildren().add(workspace);
        Button chooseFolder = Ui.iconButton("folder", "Choose workspace",
            "ghost-button", new FolderHandler());
        FocusSupport.install(chooseFolder, "Choose workspace folder");
        workspaceBar.getChildren().add(chooseFolder);

        HBox controls = new HBox(10);
        modelBox.setMinWidth(140);
        HBox.setHgrow(modelBox, Priority.SOMETIMES);
        controls.getChildren().add(fieldLabel("Model", modelBox));
        controls.getChildren().add(modelBox);
        controls.getChildren().add(Ui.spacer());
        controls.getChildren().add(runButton);
        controls.getChildren().add(cancelButton);

        HBox statusRow = new HBox(8);
        statusRow.getChildren().add(Ui.muted("Status"));
        statusRow.getChildren().add(status);

        body.getChildren().add(projectBar);
        body.getChildren().add(workspaceBar);
        body.getChildren().add(controls);
        body.getChildren().add(selectionLabel);
        body.getChildren().add(statusRow);
        return new SectionCard("Run configuration",
            "Choose a workspace and model, then start the native agent.", body);
    }

    private SectionCard createTaskCard() {
        VBox body = new VBox(10);
        VBox.setVgrow(task, Priority.ALWAYS);
        body.getChildren().add(task);

        HBox budget = new HBox(12);
        budget.getChildren().add(budgetField("Iterations", iterations));
        budget.getChildren().add(budgetField("Timeout (s)", timeout));
        budget.getChildren().add(budgetField("Max tool calls", toolCalls));
        body.getChildren().add(budget);
        body.getChildren().add(budgetError);
        return new SectionCard("Task", "Describe the change and cap the agent's work.", body);
    }

    private VBox budgetField(String caption, TextField field) {
        field.setMaxWidth(120);
        VBox box = new VBox(4);
        box.getChildren().add(fieldLabel(caption, field));
        box.getChildren().add(field);
        return box;
    }

    private Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("label-muted");
        label.setLabelFor(control);
        return label;
    }

    private SectionCard createApprovalCard() {
        VBox body = new VBox(10);
        pendingText.setWrapText(true);
        HBox actions = new HBox(8);
        actions.getChildren().add(allowButton);
        actions.getChildren().add(denyButton);
        body.getChildren().add(approvalToolLabel);
        body.getChildren().add(pendingText);
        body.getChildren().add(actions);
        return new SectionCard("Permissions",
            "Review each proposed operation before it runs.", body);
    }

    private SectionCard createTimelineCard() {
        VBox body = new VBox(8);
        VBox.setVgrow(timeline, Priority.ALWAYS);
        body.getChildren().add(timeline);
        return new SectionCard("Event timeline", "Newest activity appears at the bottom.", body);
    }

    private SectionCard createSummaryCard() {
        VBox body = new VBox(8);
        body.getChildren().add(summaryState);
        body.getChildren().add(summaryOutput);
        body.getChildren().add(summaryPlaceholder);
        return new SectionCard("Summary", "Latest state and output from the run.", body);
    }

    private void applyOrientation(double width) {
        if (width > 0 && width < COMPACT_WIDTH) {
            if (split.getOrientation() != Orientation.VERTICAL) {
                split.setOrientation(Orientation.VERTICAL);
                split.setDividerPositions(0.5);
            }
            leftColumn.setMinWidth(0);
            rightColumn.setMinWidth(0);
            leftColumn.setMinHeight(340);
            rightColumn.setMinHeight(320);
            split.setPrefHeight(900);
        } else {
            if (split.getOrientation() != Orientation.HORIZONTAL) {
                split.setOrientation(Orientation.HORIZONTAL);
                split.setDividerPositions(0.56);
            }
            leftColumn.setMinWidth(320);
            rightColumn.setMinWidth(360);
            leftColumn.setMinHeight(0);
            rightColumn.setMinHeight(0);
            split.setPrefHeight(560);
        }
    }

    // Provider and model lookups hit the database, so they run off the JavaFX thread.
    private void refreshModelsAsync() {
        this.submitTask(new LoadModelsTask());
    }

    /** Index of the project with this id, or -1 when it is absent. */
    static int indexOfProject(List<Project> projects, UUID id) {
        if (id == null) {
            return -1;
        }
        for (int index = 0; index < projects.size(); index++) {
            if (id.equals(projects.get(index).getId())) {
                return index;
            }
        }
        return -1;
    }

    /** Returns the first budget problem, or null when all three values are positive integers. */
    static String validateBudget(String iterationsValue, String timeoutValue,
                                 String toolCallsValue) {
        String problem = validatePositive("Iterations", iterationsValue);
        if (problem != null) {
            return problem;
        }
        problem = validatePositive("Timeout", timeoutValue);
        if (problem != null) {
            return problem;
        }
        return validatePositive("Max tool calls", toolCallsValue);
    }

    private static String validatePositive(String label, String value) {
        try {
            int parsed = Integer.parseInt(value == null ? "" : value.trim());
            if (parsed <= 0) {
                return label + " must be greater than zero.";
            }
        } catch (NumberFormatException error) {
            return label + " must be a whole number.";
        }
        return null;
    }

    private void reloadProjects() {
        this.submitTask(new LoadProjectsTask());
    }

    private void submitTask(Runnable task) {
        try {
            state.getExecutor().submit(task);
        } catch (RuntimeException error) {
            setStatus("Busy; try again: " + error.getMessage());
        }
    }

    // shortcut: a cancelled or blank name leaves the project unchanged.
    private String askName(String title, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        ThemeManager.install(dialog, state);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText("Name:");
        Optional<String> answer = dialog.showAndWait();
        if (!answer.isPresent()) {
            return null;
        }
        String value = answer.get().trim();
        return value.length() == 0 ? null : value;
    }

    private void saveProject(String name, String rootPath) {
        Project project = new Project();
        project.setName(name);
        project.setRootPath(rootPath);
        this.submitTask(new SaveProjectTask(project));
    }

    private void run() {
        String budgetProblem = validateBudget(iterations.getText(), timeout.getText(),
            toolCalls.getText());
        if (budgetProblem != null) {
            Ui.setStatusError(budgetError, budgetProblem);
            return;
        }
        budgetError.setText("");
        if (runId != null && state.getAgents().activeCount() > 0) {
            setStatus("An agent is already running");
            return;
        }
        String description = task.getText() == null ? "" : task.getText().trim();
        if (description.length() == 0) {
            setStatus("Describe the change before running");
            return;
        }
        int selected = modelBox.getSelectionModel().getSelectedIndex();
        ProviderAccount account = selected >= 0 && selected < modelAccounts.size()
            ? modelAccounts.get(selected) : null;
        String model = modelBox.getSelectionModel().getSelectedItem();
        if (account == null || model == null) {
            setStatus("Configure a provider and discover models first");
            return;
        }

        AgentBudget budget = new AgentBudget();
        budget.setMaxIterations(number(iterations, budget.getMaxIterations()));
        budget.setTimeoutSeconds(number(timeout, budget.getTimeoutSeconds()));
        budget.setMaxToolCalls(number(toolCalls, budget.getMaxToolCalls()));

        AgentRequest request = new AgentRequest();
        request.setTask(description);
        request.setWorkspace(workspace.getText());
        ToolRegistry scopedTools;
        try {
            scopedTools = state.toolsFor(request.getWorkspace());
        } catch (IllegalArgumentException error) {
            setStatusError("Invalid workspace: " + error.getMessage());
            return;
        }
        request.setAccount(account);
        request.setModelId(model);
        request.setAdapter(state.getProviders().adapter(account));
        request.setTools(scopedTools);
        request.setTokenizers(state.getTokenizers());
        request.setPermissions(state.getPermissions());
        request.setApprovals(approvals);
        request.setBudget(budget);

        eventItems.clear();
        summaryState.setText("State: queued");
        summaryOutput.setText("");
        showSummaryPlaceholder(true);
        setStatus("Submitting run...");
        runId = state.getAgents().submit(request, new WorkbenchAgentListener());
        setRunning(true);
        setStatusSuccess("Run " + runId + " queued");
    }

    // shortcut: invalid budget text keeps the default until the field is corrected.
    private int number(TextField field, int fallback) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private void setStatus(String text) {
        Ui.setStatus(status, text);
    }

    private void setStatusSuccess(String text) {
        Ui.setStatusSuccess(status, text);
    }

    private void setStatusError(String text) {
        Ui.setStatusError(status, text);
    }

    private void setRunning(boolean running) {
        runButton.setDisable(running);
        cancelButton.setDisable(!running);
    }

    private void updateSelectionLabel() {
        Project project = projectBox.getSelectionModel().getSelectedItem();
        int index = modelBox.getSelectionModel().getSelectedIndex();
        String account = index >= 0 && index < modelAccounts.size()
            ? modelAccounts.get(index).getDisplayName() : "none";
        String model = modelBox.getSelectionModel().getSelectedItem();
        selectionLabel.setText("Project: " + (project == null ? "none" : project.getName())
            + "    Model: " + (model == null ? "none" : model + " on " + account));
    }

    private void showSummaryPlaceholder(boolean visible) {
        summaryPlaceholder.setVisible(visible);
        summaryPlaceholder.setManaged(visible);
    }

    private void setApprovalPending(boolean pending) {
        allowButton.setDisable(!pending);
        denyButton.setDisable(!pending);
        if (pending) {
            if (!approvalCard.getStyleClass().contains("approval-card")) {
                approvalCard.getStyleClass().add("approval-card");
            }
        } else {
            approvalCard.getStyleClass().remove("approval-card");
        }
    }

    private void postEvent(String type, String payload) {
        String time = LocalTime.now().withNano(0).toString();
        eventItems.add(new TimelineRow(time, type, clip(payload, 400)));
        while (eventItems.size() > MAX_EVENTS) {
            eventItems.remove(0);
        }
        timeline.scrollTo(eventItems.size() - 1);
    }

    private String clip(String text, int limit) {
        if (text == null) {
            return "";
        }
        if (text.length() <= limit) {
            return text;
        }
        return text.substring(0, limit) + "...";
    }

    private class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            applyOrientation(newValue.doubleValue());
        }
    }

    private class FolderHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose workspace folder");
            String current = workspace.getText();
            if (current != null && current.length() > 0) {
                File folder = new File(current);
                if (folder.isDirectory()) {
                    chooser.setInitialDirectory(folder);
                }
            }
            File chosen = chooser.showDialog(
                workspace.getScene() == null ? null : workspace.getScene().getWindow());
            if (chosen != null) {
                workspace.setText(chosen.getAbsolutePath());
            }
        }
    }

    private class ProjectSelectionListener implements ChangeListener<Project> {
        public void changed(ObservableValue<? extends Project> source,
                            Project oldValue, Project newValue) {
            if (applyingProjectSelection) {
                updateSelectionLabel();
                return;
            }
            if (newValue != null) {
                selectedProjectId = newValue.getId();
                // Only a real user selection may overwrite a hand-edited workspace.
                if (newValue.getRootPath() != null && newValue.getRootPath().length() > 0) {
                    workspace.setText(newValue.getRootPath());
                }
            }
            updateSelectionLabel();
        }
    }

    private class ModelSelectionListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            updateSelectionLabel();
        }
    }

    private class NewProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose project folder");
            String current = workspace.getText();
            if (current != null && current.length() > 0) {
                File folder = new File(current);
                if (folder.isDirectory()) {
                    chooser.setInitialDirectory(folder);
                }
            }
            File chosen = chooser.showDialog(
                workspace.getScene() == null ? null : workspace.getScene().getWindow());
            if (chosen == null) {
                return;
            }
            String name = askName("New project", chosen.getName());
            if (name != null) {
                workspace.setText(chosen.getAbsolutePath());
                saveProject(name, chosen.getAbsolutePath());
            }
        }
    }

    private class NewFromWorkspaceHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String root = workspace.getText();
            if (root == null || root.trim().length() == 0) {
                setStatus("Choose a workspace folder first");
                return;
            }
            String name = askName("Project from workspace", new File(root).getName());
            if (name != null) {
                saveProject(name, root);
            }
        }
    }

    private class RenameProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Project selected = projectBox.getSelectionModel().getSelectedItem();
            if (selected == null) {
                setStatus("Select a project to rename");
                return;
            }
            String name = askName("Rename project", selected.getName());
            if (name != null) {
                submitTask(new RenameProjectTask(selected.getId(), name));
            }
        }
    }

    private class DeleteProjectHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Project selected = projectBox.getSelectionModel().getSelectedItem();
            if (selected == null) {
                setStatus("Select a project to delete");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete project \"" + selected.getName() + "\"?", ButtonType.CANCEL,
                ButtonType.OK);
            confirm.setTitle("Delete project");
            confirm.setHeaderText(null);
            ThemeManager.install(confirm, state);
            Optional<ButtonType> answer = confirm.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            submitTask(new DeleteProjectTask(selected.getId()));
        }
    }

    private class LoadProjectsTask implements Runnable {
        public void run() {
            try {
                final List<Project> loaded = state.getProjects().list(PROJECT_PAGE_SIZE, 0);
                Platform.runLater(new ShowProjects(loaded));
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not load projects: " + error.getMessage()));
            }
        }
    }

    private class ShowProjects implements Runnable {
        private final List<Project> loaded;

        ShowProjects(List<Project> value) {
            this.loaded = value;
        }

        public void run() {
            UUID target = selectedProjectId;
            projectItems.clear();
            for (int index = 0; index < loaded.size(); index++) {
                projectItems.add(loaded.get(index));
            }
            int match = indexOfProject(projectItems, target);
            applyingProjectSelection = true;
            try {
                if (projectItems.size() > 0) {
                    projectBox.getSelectionModel().select(match < 0 ? 0 : match);
                }
            } finally {
                applyingProjectSelection = false;
            }
            if (projectBox.getSelectionModel().getSelectedItem() != null) {
                selectedProjectId =
                    projectBox.getSelectionModel().getSelectedItem().getId();
            }
            updateSelectionLabel();
        }
    }

    private class LoadModelsTask implements Runnable {
        public void run() {
            try {
                ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
                ArrayList<String> ids = new ArrayList<String>();
                List<ProviderAccount> loaded = state.getProviders().listAccounts();
                for (int index = 0; index < loaded.size(); index++) {
                    ProviderAccount account = loaded.get(index);
                    List<ModelDescriptor> models =
                        state.getProviders().models(account.getId());
                    for (int position = 0; position < models.size(); position++) {
                        ids.add(models.get(position).getId());
                        accounts.add(account);
                    }
                }
                Platform.runLater(new ShowModels(ids, accounts));
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not load models: "
                    + error.getMessage()));
            }
        }
    }

    private class ShowModels implements Runnable {
        private final List<String> ids;
        private final List<ProviderAccount> accounts;

        ShowModels(List<String> idValues, List<ProviderAccount> accountValues) {
            this.ids = idValues;
            this.accounts = accountValues;
        }

        public void run() {
            int previous = modelBox.getSelectionModel().getSelectedIndex();
            modelAccounts.clear();
            modelAccounts.addAll(this.accounts);
            modelBox.setItems(FXCollections.observableArrayList(this.ids));
            if (this.ids.size() > 0) {
                int target = previous >= 0 && previous < this.ids.size() ? previous : 0;
                modelBox.getSelectionModel().select(target);
            }
            updateSelectionLabel();
        }
    }

    private class SaveProjectTask implements Runnable {
        private final Project project;

        SaveProjectTask(Project value) {
            this.project = value;
        }

        public void run() {
            try {
                state.getProjects().save(project);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not save project: " + error.getMessage()));
            }
        }
    }

    private class RenameProjectTask implements Runnable {
        private final UUID id;
        private final String name;

        RenameProjectTask(UUID idValue, String nameValue) {
            this.id = idValue;
            this.name = nameValue;
        }

        public void run() {
            try {
                state.getProjects().rename(id, name);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not rename project: " + error.getMessage()));
            }
        }
    }

    private class DeleteProjectTask implements Runnable {
        private final UUID id;

        DeleteProjectTask(UUID idValue) {
            this.id = idValue;
        }

        public void run() {
            try {
                state.getProjects().delete(id);
                Platform.runLater(new ReloadProjects());
            } catch (RuntimeException error) {
                Platform.runLater(new SetStatus("Could not delete project: " + error.getMessage()));
            }
        }
    }

    private class ReloadProjects implements Runnable {
        public void run() {
            reloadProjects();
        }
    }

    private class RunHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            run();
        }
    }

    private class CancelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (runId != null) {
                approvals.cancel();
                state.getAgents().cancel(runId);
                cancelButton.setDisable(true);
                setStatus("Cancellation requested");
            }
        }
    }

    private class AllowHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            approvals.allow();
        }
    }

    private class DenyHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            approvals.deny();
        }
    }

    private class TimelineRow {
        private final String time;
        private final String type;
        private final String detail;
        private final Node graphic;

        TimelineRow(String timeValue, String typeValue, String detailValue) {
            this.time = timeValue;
            this.type = typeValue;
            this.detail = detailValue;
            VBox box = new VBox(5);
            box.getStyleClass().add("timeline-row");
            Label timeLabel = new Label(time);
            timeLabel.getStyleClass().add("timeline-time");
            HBox heading = new HBox(8);
            heading.getChildren().add(timeLabel);
            heading.getChildren().add(Ui.chip(type));
            Label message = new Label(detail);
            message.setWrapText(true);
            box.getChildren().add(heading);
            box.getChildren().add(message);
            this.graphic = box;
        }
    }

    private class TimelineCellFactory
            implements Callback<ListView<TimelineRow>, ListCell<TimelineRow>> {
        public ListCell<TimelineRow> call(ListView<TimelineRow> list) {
            return new TimelineCell();
        }
    }

    private class TimelineCell extends ListCell<TimelineRow> {
        @Override
        protected void updateItem(TimelineRow row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
            } else {
                setGraphic(row.graphic);
            }
        }
    }

    private class AddEvent implements Runnable {
        private final String type;
        private final String payload;

        AddEvent(String typeValue, String payloadValue) {
            this.type = typeValue;
            this.payload = payloadValue;
        }

        public void run() {
            postEvent(type, payload);
        }
    }

    private class SetStatus implements Runnable {
        private final String text;

        SetStatus(String textValue) {
            this.text = textValue;
        }

        public void run() {
            setStatus(text);
        }
    }

    private class SetStatusSuccess implements Runnable {
        private final String text;

        SetStatusSuccess(String textValue) {
            this.text = textValue;
        }

        public void run() {
            setStatusSuccess(text);
        }
    }

    private class SetStatusError implements Runnable {
        private final String text;

        SetStatusError(String textValue) {
            this.text = textValue;
        }

        public void run() {
            setStatusError(text);
        }
    }

    private class FinishRun implements Runnable {
        public void run() {
            setRunning(false);
        }
    }

    private class SetSummary implements Runnable {
        private final String stateText;
        private final String outputText;

        SetSummary(String stateValue, String outputValue) {
            this.stateText = stateValue;
            this.outputText = outputValue;
        }

        public void run() {
            if (stateText != null) {
                summaryState.setText("State: " + stateText);
            }
            if (outputText != null) {
                summaryOutput.setText(outputText);
                showSummaryPlaceholder(false);
            }
        }
    }

    private class WorkbenchAgentListener implements AgentListener {
        public void onEvent(AgentEvent event) {
            Platform.runLater(new AddEvent(event.getEventType(), event.getPayloadJson()));
        }

        public void onState(AgentRun run) {
            String name = run.getState() == null ? "UNKNOWN" : run.getState().name();
            Platform.runLater(new AddEvent("state", name));
            Platform.runLater(new SetStatus("State: " + name));
            Platform.runLater(new SetSummary(name, null));
        }

        public void onOutput(String text) {
            Platform.runLater(new AddEvent("output", text));
            Platform.runLater(new SetSummary(null, text));
        }

        public void onComplete(AgentRun run) {
            String name = run.getState() == null ? "UNKNOWN" : run.getState().name();
            Platform.runLater(new AddEvent("complete", run.getId().toString()));
            Platform.runLater(new SetStatusSuccess("Completed " + run.getId()));
            Platform.runLater(new SetSummary(name, null));
            Platform.runLater(new FinishRun());
        }

        public void onError(String message) {
            state.getDiagnostics().recordError(message);
            Platform.runLater(new AddEvent("error", message));
            Platform.runLater(new SetStatusError("Error: " + message));
            Platform.runLater(new FinishRun());
        }
    }

    private class ShowApproval implements Runnable {
        private final PermissionRequest request;

        ShowApproval(PermissionRequest value) {
            this.request = value;
        }

        public void run() {
            String target = request.getPath();
            if (target == null || target.length() == 0) {
                target = request.getCommand();
            }
            if (target == null || target.length() == 0) {
                target = request.getNetworkDestination();
            }
            if (target == null || target.length() == 0) {
                target = "the workspace";
            }
            String tool = request.getTool();
            if (tool == null || tool.length() == 0) {
                tool = "workspace";
            }
            approvalToolLabel.setText("Tool awaiting approval: " + clip(tool, 120)
                + "  |  Operation: " + clip(request.getOperation(), 80)
                + (request.isDestructive() ? "  |  Destructive" : ""));
            pendingText.setText("Allow " + request.getOperation() + " on " + clip(target, 200));
            setApprovalPending(true);
            setStatus("Waiting for approval of " + clip(tool, 80));
        }
    }

    private class HideApproval implements Runnable {
        public void run() {
            approvalToolLabel.setText("Tool awaiting approval: none");
            pendingText.setText("No operation is waiting for approval.");
            setApprovalPending(false);
        }
    }

    private class WorkbenchApprovalHandler implements ApprovalHandler {
        private final Object lock = new Object();
        private CountDownLatch latch;
        private boolean result;
        private boolean pending;

        public boolean approve(PermissionRequest request) {
            CountDownLatch current = new CountDownLatch(1);
            synchronized (lock) {
                latch = current;
                result = false;
                pending = true;
            }
            Platform.runLater(new ShowApproval(request));
            boolean answered = false;
            boolean timedOut = false;
            try {
                answered = current.await(APPROVAL_WAIT_SECONDS, TimeUnit.SECONDS);
                timedOut = !answered;
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            boolean allowed;
            synchronized (lock) {
                pending = false;
                allowed = answered && result;
            }
            Platform.runLater(new HideApproval());
            if (timedOut) {
                Platform.runLater(new SetStatusError("Approval timed out; action denied."));
            }
            return allowed;
        }

        void allow() {
            finish(true);
        }

        void deny() {
            finish(false);
        }

        /** Releases a pending approval so Cancel does not wait for the timeout. */
        void cancel() {
            synchronized (lock) {
                if (!pending) {
                    return;
                }
                result = false;
                pending = false;
                CountDownLatch current = latch;
                if (current != null) {
                    current.countDown();
                }
            }
        }

        private void finish(boolean value) {
            synchronized (lock) {
                if (!pending) {
                    return;
                }
                result = value;
                pending = false;
                CountDownLatch current = latch;
                if (current != null) {
                    current.countDown();
                }
            }
        }
    }
}
