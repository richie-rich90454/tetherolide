package com.tetherolide.ui.usage;

import com.tetherolide.app.AppState;
import com.tetherolide.cache.CacheMetrics;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Token and prompt-cache accounting. */
public class UsageView {

    private final AppState state;
    private final Label summary = new Label();

    public UsageView(AppState stateValue) {
        this.state = stateValue;
        refresh();
    }

    public Parent root() {
        VBox box = new VBox(10, new Label("Usage and cache accounting"), summary);
        box.setPadding(new Insets(16));
        return box;
    }

    private void refresh() {
        CacheMetrics metrics = state.getCacheMetrics();
        summary.setText("Requests: " + metrics.getRequests()
            + "\nCached tokens: " + metrics.getCachedTokens()
            + "\nUncached tokens: " + metrics.getUncachedTokens()
            + "\nCache creation tokens: " + metrics.getCacheCreationTokens()
            + "\nCompletion tokens: " + metrics.getCompletionTokens()
            + "\nMeasured cache hit rate: " + String.format("%.1f%%", metrics.hitRate() * 100.0)
            + "\n\nServer-side cache retention is controlled by the provider and is not guaranteed.");
        summary.setWrapText(true);
    }
}
