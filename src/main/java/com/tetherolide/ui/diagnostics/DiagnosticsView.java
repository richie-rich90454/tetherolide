package com.tetherolide.ui.diagnostics;

import com.tetherolide.app.AppState;
import com.tetherolide.diagnostics.DiagnosticsSnapshot;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Live JVM, storage, and agent health snapshot. */
public class DiagnosticsView {

    private final AppState state;
    private final Label details = new Label();
    private final Timeline timer;

    public DiagnosticsView(AppState stateValue) {
        this.state = stateValue;
        timer = new Timeline(new KeyFrame(Duration.seconds(2), new RefreshHandler()));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
        refresh();
    }

    public Parent root() {
        VBox box = new VBox(10, new Label("Diagnostics"), details,
            new Button("Refresh now"));
        ((Button) box.getChildren().get(2)).setOnAction(new RefreshHandlerAction());
        box.setPadding(new Insets(16));
        return box;
    }

    private void refresh() {
        DiagnosticsSnapshot snapshot = state.getDiagnostics().sample();
        details.setText("Heap used: " + (snapshot.getHeapUsedBytes() / (1024 * 1024)) + " MiB"
            + "\nHeap maximum: " + (snapshot.getHeapMaxBytes() / (1024 * 1024)) + " MiB"
            + "\nProcess RSS estimate: "
            + (snapshot.getProcessRssEstimateBytes() / (1024 * 1024)) + " MiB"
            + "\nThreads: " + snapshot.getThreadCount()
            + "\nActive agents: " + snapshot.getActiveAgents()
            + "\nDatabase healthy: " + snapshot.isDatabaseHealthy()
            + "\nCached tokens: " + snapshot.getCachedTokens()
            + "\nCache hit rate: " + String.format("%.1f%%", snapshot.getCacheHitRate() * 100.0)
            + "\nUptime: " + (snapshot.getUptimeMillis() / 1000) + " s"
            + "\nData directory: " + state.getDataDirectory());
        details.setWrapText(true);
    }

    private class RefreshHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            refresh();
        }
    }

    private class RefreshHandlerAction
            implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            refresh();
        }
    }
}
