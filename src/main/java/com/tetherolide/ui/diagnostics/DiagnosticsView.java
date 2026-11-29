package com.tetherolide.ui.diagnostics;

import com.tetherolide.app.AppState;
import com.tetherolide.diagnostics.DiagnosticsSnapshot;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Live JVM, storage, and agent health snapshot. */
public class DiagnosticsView {

    private static final String[] STAT_NAMES = {
        "Heap used / maximum", "Process RSS (estimate)", "Threads", "Active agents",
        "Database health", "Cache hit rate", "Uptime"
    };

    private final AppState state;
    private final ScrollPane root = new ScrollPane();
    private final Label heapValue = new Label();
    private final Label rssValue = new Label();
    private final Label threadValue = new Label();
    private final Label agentValue = new Label();
    private final Label databaseValue = new Label();
    private final Label cacheValue = new Label();
    private final Label uptimeValue = new Label();
    private final Label cachedValue = new Label();
    private final Label directoryValue = new Label();
    private final Label[] statValues = {
        heapValue, rssValue, threadValue, agentValue, databaseValue, cacheValue, uptimeValue
    };
    private final Timeline timer;

    public DiagnosticsView(AppState stateValue) {
        this.state = stateValue;
        timer = new Timeline(new KeyFrame(Duration.seconds(2), new RefreshHandler()));
        timer.setCycleCount(Timeline.INDEFINITE);
        refresh();
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);
        root.sceneProperty().addListener(new SceneListener());

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Diagnostics",
            "Live health of this local instance",
            Ui.button("Refresh now", "subtle-button", new RefreshHandler())));
        inner.getChildren().add(new SectionCard("Live snapshot",
            "Sampled every two seconds while this environment is open.", statGrid()));
        inner.getChildren().add(new SectionCard("Storage and cache",
            "Values are read from the local process and database.", detailContent()));
        Label note = new Label("Process RSS is an estimate derived from JVM memory. "
            + "Every measurement stays on this device.");
        note.getStyleClass().add("footer-hint");
        note.setWrapText(true);
        inner.getChildren().add(note);

        root.setContent(inner);
        return root;
    }

    private GridPane statGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        ColumnConstraints left = new ColumnConstraints();
        left.setHgrow(Priority.ALWAYS);
        ColumnConstraints right = new ColumnConstraints();
        right.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().add(left);
        grid.getColumnConstraints().add(right);
        for (int index = 0; index < statValues.length; index++) {
            grid.add(statTile(STAT_NAMES[index], statValues[index]),
                index % 2, index / 2);
        }
        return grid;
    }

    private VBox statTile(String captionText, Label value) {
        value.getStyleClass().add("stat-value");
        Label caption = new Label(captionText);
        caption.getStyleClass().add("stat-label");
        VBox tile = new VBox(4, value, caption);
        tile.getStyleClass().add("card");
        return tile;
    }

    private VBox detailContent() {
        Label cachedCaption = Ui.muted("Cached tokens");
        Label directoryCaption = Ui.muted("Data directory");
        return new VBox(8,
            new HBox(8, cachedCaption, Ui.spacer(), cachedValue),
            new HBox(8, directoryCaption, Ui.spacer(), directoryValue));
    }

    private void refresh() {
        DiagnosticsSnapshot snapshot = state.getDiagnostics().sample();
        heapValue.setText((snapshot.getHeapUsedBytes() / (1024 * 1024)) + " / "
            + (snapshot.getHeapMaxBytes() / (1024 * 1024)) + " MiB");
        if (snapshot.getProcessRssEstimateBytes() > 0) {
            rssValue.setText((snapshot.getProcessRssEstimateBytes() / (1024 * 1024)) + " MiB");
        } else {
            rssValue.setText("Unavailable here");
        }
        threadValue.setText(Integer.toString(snapshot.getThreadCount()));
        agentValue.setText(Integer.toString(snapshot.getActiveAgents()));
        databaseValue.setText(snapshot.isDatabaseHealthy() ? "Healthy" : "Unavailable");
        cacheValue.setText(String.format("%.1f%%", snapshot.getCacheHitRate() * 100.0));
        uptimeValue.setText((snapshot.getUptimeMillis() / 1000) + " s");
        cachedValue.setText(Long.toString(snapshot.getCachedTokens()));
        directoryValue.setText(state.getDataDirectory().toString());
    }

    private class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    // MainShell keeps views in a cache, so the timer only runs while this view is mounted.
    private class SceneListener implements ChangeListener<Scene> {
        public void changed(ObservableValue<? extends Scene> source, Scene oldScene,
                            Scene newScene) {
            if (newScene == null) {
                timer.stop();
            } else {
                refresh();
                timer.play();
            }
        }
    }
}
