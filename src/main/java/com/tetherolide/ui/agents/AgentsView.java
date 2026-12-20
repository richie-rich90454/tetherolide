package com.tetherolide.ui.agents;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentListener;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;
import java.util.List;
import java.util.UUID;

public final class AgentsView {

    private final AppState state;
    private final ObservableList<AgentRun> runs = FXCollections.observableArrayList();
    private final ListView<AgentRun> list = new ListView<AgentRun>(runs);
    private final VBox listArea = new VBox(8);
    private final VBox recoveryArea = new VBox(6);
    private final Label activeChip = Ui.chip("Active runs: 0");
    private final Label persistedChip = Ui.chip("Persisted runs: 0");
    private final Label status = Ui.status("");
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private final Button resumeButton = Ui.button("Resume", "ghost-button",
        new ResumeHandler());
    private boolean refreshing;
    private boolean resuming;
    private volatile String buildError = "";

    public AgentsView(AppState stateValue) {
        this.state = stateValue;
        list.setCellFactory(new RunCellFactory());
        list.setAccessibleText("Agent runs");
        status.setAccessibleRole(AccessibleRole.TEXT);
        list.getSelectionModel().selectedItemProperty().addListener(new SelectionListener());
        FocusSupport.install(refreshButton, "Refresh agent runs");
        FocusSupport.install(resumeButton, "Resume selected agent run");
        updateResumeButton();
        refresh();
    }

    public Parent root() {
        SectionCard overview = new SectionCard("Overview",
            "Live activity and persisted runs available for recovery",
            Ui.row(8, activeChip, persistedChip));
        SectionCard runCard = new SectionCard("Agent runs",
            "Recent runs with their current execution state", listArea);
        SectionCard recoveryCard = new SectionCard("Startup recovery",
            "Interrupted runs are paused or cancelled; nothing is replayed automatically.",
            recoveryArea);

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Agents",
            "Monitor agent execution and resume persisted work.",
            Ui.row(8, refreshButton, resumeButton)));
        page.getChildren().add(overview);
        page.getChildren().add(runCard);
        page.getChildren().add(recoveryCard);
        page.getChildren().add(status);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        return scroll;
    }

    private void refresh() {
        if (refreshing) {
            Ui.setStatus(status, "A refresh is already running.");
            return;
        }
        refreshing = true;
        refreshButton.setDisable(true);
        updateResumeButton();
        Ui.setStatus(status, "Loading runs in the background...");
        try {
            state.getExecutor().submit(new RefreshTask());
        } catch (RuntimeException error) {
            refreshing = false;
            refreshButton.setDisable(false);
            updateResumeButton();
            Ui.setStatusError(status, "Could not refresh runs: " + failureText(error));
        }
    }

    private void applyRuns(List<AgentRun> recent, int activeCount) {
        refreshing = false;
        refreshButton.setDisable(false);
        activeChip.setText("Active runs: " + activeCount);
        persistedChip.setText("Persisted runs: " + recent.size());
        runs.clear();
        runs.addAll(recent);
        listArea.getChildren().clear();
        if (recent.size() == 0) {
            listArea.getChildren().add(new EmptyState("agents", "No agent runs yet",
                "Start a task in Edit mode. Runs are persisted with checkpoints and "
                + "appear here."));
            Ui.setStatus(status, "No agent runs recorded yet.");
        } else {
            listArea.getChildren().add(list);
            Ui.setStatusSuccess(status, "Loaded " + recent.size() + " agent run(s).");
        }
        recoveryArea.getChildren().clear();
        List<String> notices = state.getRecoveryNotices();
        if (notices.size() == 0) {
            recoveryArea.getChildren().add(Ui.muted("No interrupted runs were found at startup."));
        } else {
            for (int index = 0; index < notices.size(); index++) {
                recoveryArea.getChildren().add(Ui.muted(notices.get(index)));
            }
        }
        updateResumeButton();
    }

    private void resume() {
        if (resuming || refreshing) {
            Ui.setStatus(status, "A resume or refresh is already running.");
            return;
        }
        AgentRun selected = list.getSelectionModel().getSelectedItem();
        if (!isResumable(selected)) {
            Ui.setStatusError(status, "Select a paused, waiting, cancelled or failed run.");
            return;
        }
        UUID runId = selected.getId();
        resuming = true;
        refreshButton.setDisable(true);
        updateResumeButton();
        Ui.setStatus(status, "Resuming run " + runId + "...");
        try {
            state.getExecutor().submit(new ResumeTask(runId, selected));
        } catch (RuntimeException error) {
            finishResume();
            Ui.setStatusError(status, "Could not resume run: " + failureText(error));
        }
    }

    private void finishResume() {
        resuming = false;
        refreshButton.setDisable(false);
        updateResumeButton();
    }

    private AgentRequest buildRequest(AgentRun run) {
        ProviderAccount account = findAccount(run.getProviderAccountId());
        if (account == null) {
            buildError = "The run's provider account is no longer configured.";
            // why: without its account the run cannot be rebuilt.
            return null;
        }
        ToolRegistry scoped;
        try {
            scoped = state.toolsFor(run.getWorkspace());
        } catch (IllegalArgumentException error) {
            buildError = "The run's workspace is unavailable: " + failureText(error);
            // why: an unavailable workspace blocks rebuilding the run.
            return null;
        }
        AgentRequest request = new AgentRequest();
        request.setTask(run.getTask());
        request.setWorkspace(run.getWorkspace());
        request.setAccount(account);
        request.setModelId(run.getModelId());
        request.setAdapter(state.getProviders().adapter(account));
        request.setTools(scoped);
        request.setTokenizers(state.getTokenizers());
        request.setPermissions(state.getPermissions());
        request.setApprovals(new DenyApprovals());
        request.setBudget(new AgentBudget());
        return request;
    }

    private ProviderAccount findAccount(UUID id) {
        if (id == null) {
            // why: no id means there is nothing to look up.
            return null;
        }
        List<ProviderAccount> accounts = state.getProviders().listAccounts();
        for (int index = 0; index < accounts.size(); index++) {
            ProviderAccount account = accounts.get(index);
            if (id.equals(account.getId())) {
                return account;
            }
        }
        // why: no configured account matches the id.
        return null;
    }

    private static boolean isResumable(AgentRun run) {
        if (run == null) {
            return false;
        }
        AgentState value = run.getState();
        return value == AgentState.PAUSED || value == AgentState.WAITING_FOR_APPROVAL
            || value == AgentState.CANCELLED || value == AgentState.FAILED;
    }

    private static String failureText(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }

    private void updateResumeButton() {
        AgentRun selected = list.getSelectionModel().getSelectedItem();
        boolean enabled = !refreshing && !resuming && isResumable(selected);
        resumeButton.setDisable(!enabled);
    }

    private final class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    private final class ResumeHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            resume();
        }
    }

    private final class SelectionListener implements ChangeListener<AgentRun> {
        public void changed(ObservableValue<? extends AgentRun> source,
                            AgentRun oldValue, AgentRun newValue) {
            updateResumeButton();
        }
    }

    private final class RefreshTask implements Runnable {
        public void run() {
            List<AgentRun> recent = null;
            int active = 0;
            String error = null;
            try {
                recent = state.getAgents().recentRuns(200);
                active = state.getAgents().activeCount();
            } catch (RuntimeException failure) {
                error = failureText(failure);
            }
            Platform.runLater(new RefreshPosted(recent, active, error));
        }
    }

    private final class RefreshPosted implements Runnable {
        private final List<AgentRun> recent;
        private final int active;
        private final String error;

        RefreshPosted(List<AgentRun> values, int activeCount, String errorMessage) {
            this.recent = values;
            this.active = activeCount;
            this.error = errorMessage;
        }

        public void run() {
            if (error != null) {
                refreshing = false;
                refreshButton.setDisable(false);
                updateResumeButton();
                Ui.setStatusError(status, "Could not refresh runs: " + error);
                return;
            }
            applyRuns(this.recent, this.active);
        }
    }

    private final class ResumeTask implements Runnable {
        private final UUID runId;
        private final AgentRun run;

        ResumeTask(UUID idValue, AgentRun runValue) {
            this.runId = idValue;
            this.run = runValue;
        }

        public void run() {
            try {
                AgentRequest request = buildRequest(this.run);
                if (request == null) {
                    Platform.runLater(new ResumeFailed(AgentsView.this.buildError));
                    return;
                }
                state.getAgents().resume(this.runId, request, new ResumeListener());
            } catch (RuntimeException error) {
                Platform.runLater(new ResumeFailed(failureText(error)));
            }
        }
    }

    private final class ResumeListener implements AgentListener {
        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
            Platform.runLater(new ResumeProgress(run));
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            Platform.runLater(new ResumeSucceeded(run));
        }

        public void onError(String message) {
            Platform.runLater(new ResumeFailed(message));
        }
    }

    private final class ResumeProgress implements Runnable {
        private final AgentRun run;

        ResumeProgress(AgentRun value) {
            this.run = value;
        }

        public void run() {
            AgentState value = this.run.getState();
            String label = value == null ? "UNKNOWN" : value.name();
            Ui.setStatus(status, "Run " + this.run.getId() + " state: " + label);
        }
    }

    private final class ResumeSucceeded implements Runnable {
        private final AgentRun run;

        ResumeSucceeded(AgentRun value) {
            this.run = value;
        }

        public void run() {
            finishResume();
            AgentState value = this.run.getState();
            String label = value == null ? "COMPLETED" : value.name();
            Ui.setStatusSuccess(status, "Resumed run " + this.run.getId()
                + " finished: " + label);
        }
    }

    private final class ResumeFailed implements Runnable {
        private final String message;

        ResumeFailed(String value) {
            this.message = value;
        }

        public void run() {
            finishResume();
            Ui.setStatusError(status, "Could not resume run: "
                + (this.message == null ? "unknown error" : this.message));
        }
    }

    private final class RunCellFactory implements Callback<ListView<AgentRun>, ListCell<AgentRun>> {
        public ListCell<AgentRun> call(ListView<AgentRun> view) {
            return new RunCell();
        }
    }

    private final class RunCell extends ListCell<AgentRun> {

        @Override
        protected void updateItem(AgentRun item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            AgentState runState = item.getState();
            Label badge = new Label(runState == null ? "UNKNOWN" : runState.name());
            badge.getStyleClass().add("badge");
            String task = item.getTask();
            Label title = new Label(task == null || task.length() == 0 ? "Untitled run" : task);
            title.getStyleClass().add("list-title");
            title.setWrapText(true);
            Label subtitle = new Label("Run " + item.getId().toString());
            subtitle.getStyleClass().add("list-subtitle");
            VBox text = new VBox(2, title, subtitle);
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox graphic = new HBox(10, badge, text);
            graphic.setAlignment(Pos.CENTER_LEFT);
            setGraphic(graphic);
            setText(null);
        }
    }

    private static final class DenyApprovals implements ApprovalHandler {

        // A resumed run has no interactive approval UI here; refuse protected work.
        public boolean approve(PermissionRequest request) {
            return false;
        }
    }
}
