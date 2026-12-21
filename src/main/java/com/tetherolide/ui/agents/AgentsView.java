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
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.DesignTokens;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToolBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

/**
 * Agent monitor: a run table with a summary and event detail pane, plus
 * recovery notices rendered as rows above the runs.
 */
public final class AgentsView {

    private static final int MAX_RUNS = 200;
    private static final int MAX_DETAIL_EVENTS = 200;
    private static final int TABLE_ROWS = 9;
    private static final int PAYLOAD_PREVIEW = 140;

    /** Documented focus-switch key between the run list and the event detail pane. */
    public static final String FOCUS_SWITCH_SHORTCUT = "F6";

    private final AppState state;
    private final ObservableList<AgentRun> runs = FXCollections.observableArrayList();
    private final TableView<AgentRun> runTable = new TableView<AgentRun>(runs);
    private final VBox runListArea = new VBox(8);
    private final VBox recoveryArea = new VBox(6);
    private final Label activeChip = Ui.chip("Active runs: 0");
    private final Label persistedChip = Ui.chip("Persisted runs: 0");
    private final Label status = Ui.status("");
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private final Button resumeButton = Ui.button("Resume", "ghost-button",
        new ResumeHandler());
    private final Button cancelButton = Ui.button("Cancel", "danger-button",
        new CancelHandler());
    private final GridPane summaryArea = new GridPane();
    private final ListView<AgentEvent> eventList = new ListView<AgentEvent>();
    private UUID pendingEventsRun;
    private boolean refreshing;
    private boolean resuming;
    private boolean cancelling;
    private volatile String buildError = "";

    public AgentsView(AppState stateValue) {
        this.state = stateValue;
        configureRunTable();
        configureEvents();
        status.setAccessibleRole(AccessibleRole.TEXT);
        runTable.setAccessibleHelp("Press " + FOCUS_SWITCH_SHORTCUT
            + " to move focus to the events list.");
        eventList.setAccessibleHelp("Press " + FOCUS_SWITCH_SHORTCUT
            + " to move focus to the run list.");
        runTable.getSelectionModel().selectedItemProperty().addListener(new SelectionListener());
        FocusSupport.install(refreshButton, "Refresh agent runs");
        FocusSupport.install(resumeButton, "Resume selected agent run");
        FocusSupport.install(cancelButton, "Cancel selected agent run");
        updateActions();
        refresh();
    }

    public Parent root() {
        ToolBar toolbar = new ToolBar(refreshButton, resumeButton, cancelButton,
            Ui.spacer(), activeChip, persistedChip);
        toolbar.setId("agents-toolbar");

        VBox runPane = new VBox(8, recoveryArea, runListArea);
        runPane.setId("agents-run-pane");
        runListArea.getChildren().setAll(Ui.muted("Loading agent runs..."));
        VBox.setVgrow(runListArea, Priority.ALWAYS);

        summaryArea.setHgap(DesignTokens.SPACE_3);
        summaryArea.setVgap(DesignTokens.SPACE_1);
        VBox detailPane = new VBox(8, Ui.heading("Run summary"), summaryArea,
            Ui.heading("Events"), eventList);
        detailPane.setId("agents-detail-pane");
        VBox.setVgrow(eventList, Priority.ALWAYS);

        SplitPane split = new SplitPane(runPane, detailPane);
        split.setId("agents-split");
        split.setDividerPositions(0.55);
        VBox.setVgrow(split, Priority.ALWAYS);

        VBox page = new VBox(12);
        page.setId("agents-workspace");
        page.getStyleClass().addAll("page", "page-inner");
        page.addEventFilter(KeyEvent.KEY_PRESSED, new FocusSwitchHandler());
        page.getChildren().add(new PageHeader("Agents",
            "Monitor agent execution and resume persisted work.", toolbar));
        page.getChildren().add(split);
        page.getChildren().add(status);
        return page;
    }

    private void configureRunTable() {
        runTable.setAccessibleText("Agent runs");
        runTable.setPlaceholder(new EmptyState("agents", "No agent runs yet",
            "Start a task in Edit mode. Runs are persisted with checkpoints and "
            + "appear here."));
        runTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        runTable.getColumns().add(runColumn("State", 0, 110));
        runTable.getColumns().add(runColumn("Task", 1, 260));
        runTable.getColumns().add(runColumn("Model", 2, 130));
        runTable.getColumns().add(runColumn("Workspace", 3, 190));
        runTable.getColumns().add(runColumn("Updated", 4, 150));
        runTable.setPrefHeight(DesignTokens.TABLE_ROW * TABLE_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
    }

    private void configureEvents() {
        eventList.setAccessibleText("Events for the selected run");
        eventList.setPlaceholder(Ui.muted("Select a run to inspect its events."));
        eventList.setCellFactory(new EventCellFactory());
    }

    private void refresh() {
        if (refreshing) {
            Ui.setStatus(status, "A refresh is already running.");
            return;
        }
        refreshing = true;
        updateActions();
        Ui.setStatus(status, "Loading runs in the background...");
        try {
            state.getExecutor().submit(new RefreshTask());
        } catch (RuntimeException error) {
            refreshing = false;
            updateActions();
            Ui.setStatusError(status, "Could not refresh runs: " + failureText(error));
        }
    }

    private void applyRuns(List<AgentRun> recent, int activeCount) {
        refreshing = false;
        activeChip.setText("Active runs: " + activeCount);
        persistedChip.setText("Persisted runs: " + recent.size());
        runs.setAll(recent);
        runListArea.getChildren().setAll(runTable);
        if (recent.size() == 0) {
            Ui.setStatus(status, "No agent runs recorded yet.");
        } else {
            Ui.setStatusSuccess(status, "Loaded " + recent.size() + " agent run(s).");
        }
        renderRecoveryNotices();
        updateActions();
    }

    private void renderRecoveryNotices() {
        recoveryArea.getChildren().clear();
        List<String> notices = state.getRecoveryNotices();
        for (int index = 0; index < notices.size(); index++) {
            Label badge = new Label("Recovery");
            badge.getStyleClass().add("badge");
            Label notice = new Label(notices.get(index));
            notice.getStyleClass().add("label-muted");
            notice.setWrapText(true);
            HBox row = new HBox(8, badge, notice);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("timeline-row");
            recoveryArea.getChildren().add(row);
        }
    }

    private void resume() {
        if (resuming || refreshing) {
            Ui.setStatus(status, "A resume or refresh is already running.");
            return;
        }
        AgentRun selected = runTable.getSelectionModel().getSelectedItem();
        if (!isResumable(selected)) {
            Ui.setStatusError(status, "Select a paused, waiting, cancelled or failed run.");
            return;
        }
        UUID runId = selected.getId();
        resuming = true;
        updateActions();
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
        updateActions();
    }

    private void cancel() {
        if (refreshing || resuming || cancelling) {
            Ui.setStatus(status, "Another run action is already in progress.");
            return;
        }
        AgentRun selected = runTable.getSelectionModel().getSelectedItem();
        if (!isCancellable(selected)) {
            Ui.setStatusError(status, "Select a run that is still active.");
            return;
        }
        UUID runId = selected.getId();
        cancelling = true;
        updateActions();
        Ui.setStatus(status, "Cancelling run " + runId + "...");
        try {
            state.getAgents().cancel(runId);
        } catch (RuntimeException error) {
            Ui.setStatusError(status, "Could not cancel run: " + failureText(error));
        } finally {
            cancelling = false;
        }
        updateActions();
        refresh();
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

    /** True when a run can be resumed instead of being left alone. */
    static boolean isResumable(AgentRun run) {
        if (run == null) {
            return false;
        }
        AgentState value = run.getState();
        return value == AgentState.PAUSED || value == AgentState.WAITING_FOR_APPROVAL
            || value == AgentState.CANCELLED || value == AgentState.FAILED;
    }

    /** True when a run is neither finished nor already cancelled. */
    static boolean isCancellable(AgentRun run) {
        if (run == null) {
            return false;
        }
        AgentState value = run.getState();
        if (value == null) {
            return false;
        }
        return value != AgentState.COMPLETED && value != AgentState.FAILED
            && value != AgentState.CANCELLED;
    }

    /** ISO-8601 timestamp for a stored millisecond value, or a not-recorded label. */
    static String timestampLabel(long epochMillis) {
        if (epochMillis <= 0L) {
            return "not recorded";
        }
        return java.time.Instant.ofEpochMilli(epochMillis).toString();
    }

    /** One-line preview that never grows past the event pane width. */
    static String shorten(String raw) {
        if (raw == null) {
            return "";
        }
        String single = raw.replace('\n', ' ').replace('\r', ' ');
        if (single.length() <= PAYLOAD_PREVIEW) {
            return single;
        }
        return single.substring(0, PAYLOAD_PREVIEW) + "...";
    }

    private static String failureText(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }

    private void updateActions() {
        AgentRun selected = runTable.getSelectionModel().getSelectedItem();
        boolean busy = refreshing || resuming || cancelling;
        boolean canResume = !busy && isResumable(selected);
        boolean canCancel = !busy && isCancellable(selected);
        resumeButton.setDisable(!canResume);
        cancelButton.setDisable(!canCancel);
        refreshButton.setDisable(busy);
    }

    private void showSummary(AgentRun run) {
        summaryArea.getChildren().clear();
        if (run == null) {
            Label hint = Ui.muted("Select a run to see its state, model and workspace.");
            summaryArea.add(hint, 0, 0);
            return;
        }
        AgentState value = run.getState();
        addSummary(0, "State", value == null ? "UNKNOWN" : value.name());
        addSummary(1, "Run", run.getId() == null ? "unknown" : run.getId().toString());
        addSummary(2, "Model", run.getModelId() == null ? "unknown" : run.getModelId());
        addSummary(3, "Workspace", run.getWorkspace() == null ? "unknown" : run.getWorkspace());
        addSummary(4, "Harness", run.getHarnessId() == null ? "unknown" : run.getHarnessId());
        addSummary(5, "Created", timestampLabel(run.getCreatedAt()));
        addSummary(6, "Updated", timestampLabel(run.getUpdatedAt()));
        addSummary(7, "Checkpoint", run.getCheckpointId() == null ? "none"
            : run.getCheckpointId().toString());
    }

    private void addSummary(int row, String name, String value) {
        Label key = new Label(name);
        key.getStyleClass().add("list-subtitle");
        Label body = new Label(value);
        body.getStyleClass().add("list-title");
        body.setWrapText(true);
        summaryArea.add(key, 0, row);
        summaryArea.add(body, 1, row);
    }

    private void loadEvents(AgentRun run) {
        if (run == null) {
            pendingEventsRun = null;
            eventList.getItems().clear();
            eventList.setPlaceholder(Ui.muted("Select a run to inspect its events."));
            return;
        }
        pendingEventsRun = run.getId();
        eventList.getItems().clear();
        eventList.setPlaceholder(Ui.muted("Loading events..."));
        try {
            state.getExecutor().submit(new LoadEventsTask(run.getId()));
        } catch (RuntimeException error) {
            eventList.setPlaceholder(Ui.muted("Could not load events: " + failureText(error)));
        }
    }

    private TableColumn<AgentRun, String> runColumn(String title, int field, double width) {
        TableColumn<AgentRun, String> column = new TableColumn<AgentRun, String>(title);
        column.setCellValueFactory(new RunCellValue(field));
        column.setPrefWidth(width);
        return column;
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

    private final class CancelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            cancel();
        }
    }

    /** F6 moves focus between the run list and the event detail pane. */
    private final class FocusSwitchHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() != KeyCode.F6) {
                return;
            }
            event.consume();
            if (eventList.isFocusWithin()) {
                runTable.requestFocus();
            } else {
                eventList.requestFocus();
            }
        }
    }

    private final class SelectionListener implements ChangeListener<AgentRun> {
        public void changed(ObservableValue<? extends AgentRun> source,
                            AgentRun oldValue, AgentRun newValue) {
            updateActions();
            showSummary(newValue);
            loadEvents(newValue);
        }
    }

    private final class RefreshTask implements Runnable {
        public void run() {
            List<AgentRun> recent = null;
            int active = 0;
            String error = null;
            try {
                recent = state.getAgents().recentRuns(MAX_RUNS);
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
                updateActions();
                Ui.setStatusError(status, "Could not refresh runs: " + error);
                return;
            }
            applyRuns(this.recent, this.active);
        }
    }

    private final class LoadEventsTask implements Runnable {
        private final UUID runId;

        LoadEventsTask(UUID runIdValue) {
            this.runId = runIdValue;
        }

        public void run() {
            // Event history is database I/O, so it never runs on the JavaFX thread.
            ArrayList<AgentEvent> events = new ArrayList<AgentEvent>();
            String error = null;
            try {
                AgentRepository repository = new AgentRepository(state.getDatabase());
                events.addAll(repository.loadEvents(this.runId));
            } catch (RuntimeException failure) {
                error = failureText(failure);
            }
            Platform.runLater(new EventsPosted(this.runId, events, error));
        }
    }

    private final class EventsPosted implements Runnable {
        private final UUID runId;
        private final ArrayList<AgentEvent> events;
        private final String error;

        EventsPosted(UUID runIdValue, ArrayList<AgentEvent> eventValues, String errorValue) {
            this.runId = runIdValue;
            this.events = eventValues;
            this.error = errorValue;
        }

        public void run() {
            if (this.runId == null || !this.runId.equals(pendingEventsRun)) {
                return;
            }
            if (this.error != null) {
                eventList.setPlaceholder(Ui.muted("Could not load events: " + this.error));
                return;
            }
            int start = Math.max(0, this.events.size() - MAX_DETAIL_EVENTS);
            eventList.getItems().setAll(this.events.subList(start, this.events.size()));
            if (this.events.size() == 0) {
                eventList.setPlaceholder(Ui.muted("No events recorded for this run."));
            }
            if (start > 0) {
                eventList.setPlaceholder(Ui.muted("Showing the newest " + MAX_DETAIL_EVENTS
                    + " of " + this.events.size() + " events."));
            }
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

    private final class RunCellValue
            implements Callback<TableColumn.CellDataFeatures<AgentRun, String>,
                ObservableValue<String>> {

        private final int field;

        RunCellValue(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<AgentRun, String> features) {
            return new ReadOnlyStringWrapper(value(features.getValue()));
        }

        private String value(AgentRun run) {
            if (run == null) {
                return "";
            }
            switch (field) {
                case 0:
                    return run.getState() == null ? "UNKNOWN" : run.getState().name();
                case 1:
                    String task = run.getTask();
                    return task == null || task.length() == 0 ? "Untitled run" : task;
                case 2:
                    return run.getModelId() == null ? "unknown" : run.getModelId();
                case 3:
                    return run.getWorkspace() == null ? "unknown" : run.getWorkspace();
                case 4:
                    return timestampLabel(run.getUpdatedAt());
                default:
                    return "";
            }
        }
    }

    private final class EventCellFactory
            implements Callback<ListView<AgentEvent>, ListCell<AgentEvent>> {

        public ListCell<AgentEvent> call(ListView<AgentEvent> view) {
            return new EventCell();
        }
    }

    private final class EventCell extends ListCell<AgentEvent> {

        @Override
        protected void updateItem(AgentEvent item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                setAccessibleText("");
                return;
            }
            Label badge = new Label(item.getEventType());
            badge.getStyleClass().add("badge");
            Label time = new Label(timestampLabel(item.getCreatedAt()));
            time.getStyleClass().add("timeline-time");
            Label payload = new Label(shorten(item.getPayloadJson()));
            payload.getStyleClass().add("list-subtitle");
            payload.setWrapText(true);
            HBox header = new HBox(8, badge, time);
            header.setAlignment(Pos.CENTER_LEFT);
            setGraphic(new VBox(2, header, payload));
            setText(null);
            setAccessibleText(item.getEventType() + ", " + timestampLabel(item.getCreatedAt())
                + ", " + shorten(item.getPayloadJson()));
        }
    }

    private static final class DenyApprovals implements ApprovalHandler {

        // A resumed run has no interactive approval UI here; refuse protected work.
        public boolean approve(PermissionRequest request) {
            return false;
        }
    }
}
