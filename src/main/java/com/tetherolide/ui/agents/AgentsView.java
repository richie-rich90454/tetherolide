package com.tetherolide.ui.agents;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.AgentRun;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import java.util.List;

/** Agent center: persisted runs and their recovery state. */
public class AgentsView {

    private final AppState state;
    private final ObservableList<String> entries = FXCollections.observableArrayList();
    private final ListView<String> list = new ListView<String>(entries);
    private final Label status = new Label("Runs are persisted with checkpoints");

    public AgentsView(AppState stateValue) {
        this.state = stateValue;
        refresh();
    }

    public Parent root() {
        BorderPane root = new BorderPane();
        Button refreshButton = new Button("Refresh");
        refreshButton.setOnAction(new RefreshHandler());
        VBox left = new VBox(8, new Label("Agent runs"), list, refreshButton, status);
        left.setPadding(new Insets(12));
        root.setLeft(left);
        return root;
    }

    private void refresh() {
        entries.clear();
        List<AgentRun> runs = state.getAgents().recentRuns(200);
        for (int index = 0; index < runs.size(); index++) {
            AgentRun run = runs.get(index);
            entries.add(run.getState().name() + "  " + run.getId() + "  "
                + (run.getTask() == null ? "" : run.getTask()));
        }
    }

    private class RefreshHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            refresh();
        }
    }
}
