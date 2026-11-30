package com.tetherolide.ui.agents;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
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

public class AgentsView {

    private final AppState state;
    private final ObservableList<AgentRun> runs = FXCollections.observableArrayList();
    private final ListView<AgentRun> list = new ListView<AgentRun>(runs);
    private final VBox listArea = new VBox(8);
    private final VBox recoveryArea = new VBox(6);
    private final Label activeChip = Ui.chip("Active runs: 0");
    private final Label persistedChip = Ui.chip("Persisted runs: 0");
    private final Label status = Ui.status("Ready");
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private boolean refreshing;

    public AgentsView(AppState stateValue) {
        this.state = stateValue;
        list.setCellFactory(new RunCellFactory());
        FocusSupport.install(refreshButton, "Refresh agent runs");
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
            "Monitor agent execution and resume persisted work.", refreshButton));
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
        Ui.setStatus(status, "Loading runs in the background...");
        try {
            state.getExecutor().submit(new RefreshTask());
        } catch (RuntimeException error) {
            refreshing = false;
            refreshButton.setDisable(false);
            Ui.setStatusError(status, "Could not refresh runs: " + error.getMessage());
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
    }

    private class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    private class RefreshTask implements Runnable {
        public void run() {
            List<AgentRun> recent = null;
            int active = 0;
            String error = null;
            try {
                recent = state.getAgents().recentRuns(200);
                active = state.getAgents().activeCount();
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new RefreshPosted(recent, active, error));
        }
    }

    private class RefreshPosted implements Runnable {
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
                Ui.setStatusError(status, "Could not refresh runs: " + error);
                return;
            }
            applyRuns(this.recent, this.active);
        }
    }

    private class RunCellFactory implements Callback<ListView<AgentRun>, ListCell<AgentRun>> {
        public ListCell<AgentRun> call(ListView<AgentRun> view) {
            return new RunCell();
        }
    }

    private class RunCell extends ListCell<AgentRun> {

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
}
