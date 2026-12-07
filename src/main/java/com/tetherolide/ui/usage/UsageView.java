package com.tetherolide.ui.usage;

import com.tetherolide.app.AppState;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import java.util.ArrayList;

public final class UsageView {

    private static final double COMPACT_WIDTH = 900;

    private final AppState state;
    private final VBox countersArea = new VBox(8);
    private final VBox cacheArea = new VBox(8);
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private StackRow tilesRow;
    private double currentWidth;

    public UsageView(AppState stateValue) {
        this.state = stateValue;
        FocusSupport.install(refreshButton, "Refresh usage metrics");
        refresh();
    }

    public Parent root() {
        SectionCard counters = new SectionCard("Token counters",
            "Provider-reported usage accumulated in this session", countersArea);
        SectionCard cache = new SectionCard("Cache metrics",
            "Measured prompt-cache activity", cacheArea);
        SectionCard note = new SectionCard("About these numbers", null,
            Ui.muted("Server-side cache retention is controlled by the provider and is not "
                + "guaranteed. Tetherolide reports the counters providers return; it does not "
                + "control how long a cached prefix is retained or what hit rate is achieved."));

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Usage",
            "Token accounting and prompt-cache measurements.",
            Ui.row(8, refreshButton)));
        page.getChildren().add(counters);
        page.getChildren().add(cache);
        page.getChildren().add(note);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        scroll.widthProperty().addListener(new WidthListener());
        return scroll;
    }

    public void refresh() {
        CacheMetrics metrics = state.getCacheMetrics();
        countersArea.getChildren().clear();
        cacheArea.getChildren().clear();
        if (metrics.getRequests() == 0) {
            countersArea.getChildren().add(new EmptyState("usage", "No requests recorded yet",
                "Token counters update after the first provider request."));
            cacheArea.getChildren().add(Ui.muted("No cache activity has been measured yet."));
            return;
        }
        tilesRow = new StackRow(16,
            tile("Requests", Long.toString(metrics.getRequests())),
            tile("Cached tokens", Long.toString(metrics.getCachedTokens())),
            tile("Uncached tokens", Long.toString(metrics.getUncachedTokens())),
            tile("Cache creation", Long.toString(metrics.getCacheCreationTokens())),
            tile("Completion tokens", Long.toString(metrics.getCompletionTokens())));
        tilesRow.apply(currentWidth);
        countersArea.getChildren().add(tilesRow.node());
        cacheArea.getChildren().add(tile("Measured hit rate",
            String.format("%.1f%%", metrics.hitRate() * 100.0)));
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private VBox tile(String name, String value) {
        Label number = new Label(value);
        number.getStyleClass().add("stat-value");
        number.setAccessibleText(name + ": " + value);
        Label caption = new Label(name);
        caption.getStyleClass().add("stat-label");
        return new VBox(4, number, caption);
    }

    private class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            currentWidth = newValue.doubleValue();
            if (tilesRow != null) {
                tilesRow.apply(currentWidth);
            }
        }
    }

    private final class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    /** Swaps a horizontal row for a vertical stack below the compact threshold. */
    private static final class StackRow {

        private final HBox row;
        private final VBox column = new VBox();
        private final VBox host = new VBox();
        private boolean narrow;

        StackRow(double spacing, Node... children) {
            this.row = new HBox(spacing, children);
            this.column.setSpacing(spacing);
            this.host.getChildren().add(this.row);
        }

        VBox node() {
            return this.host;
        }

        void apply(double width) {
            boolean stack = stacked(width);
            if (stack == this.narrow) {
                return;
            }
            this.narrow = stack;
            if (stack) {
                ArrayList<Node> items = new ArrayList<Node>(this.row.getChildren());
                this.row.getChildren().clear();
                this.column.getChildren().setAll(items);
                this.host.getChildren().setAll(this.column);
            } else {
                ArrayList<Node> items = new ArrayList<Node>(this.column.getChildren());
                this.column.getChildren().clear();
                this.row.getChildren().setAll(items);
                this.host.getChildren().setAll(this.row);
            }
        }
    }
}
