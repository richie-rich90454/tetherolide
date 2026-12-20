package com.tetherolide.ui.integrations;

import com.tetherolide.ui.components.Ui;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

/** Compact two-line row for the Integrations master list. */
final class IntegrationEntryCell extends ListCell<IntegrationEntry> {

    private final Label title = new Label();
    private final Label kind = new Label();
    private final Label stateLabel = new Label();
    private final VBox body = new VBox(3);

    IntegrationEntryCell() {
        title.getStyleClass().add("list-title");
        kind.getStyleClass().add("list-subtitle");
        stateLabel.getStyleClass().add("chip");
        HBox header = new HBox(8, title, Ui.spacer(), stateLabel);
        body.getChildren().addAll(header, kind);
    }

    protected void updateItem(IntegrationEntry item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            setText(null);
            setAccessibleText("");
            return;
        }
        title.setText(item.getTitle());
        kind.setText(item.getKindLabel());
        stateLabel.setText(item.getStateText());
        stateLabel.getStyleClass().removeAll("status-success", "status-error",
            "label-muted");
        stateLabel.getStyleClass().add(item.getTone());
        setText(null);
        setGraphic(body);
        setAccessibleText(item.getTitle() + ", " + item.getKindLabel() + ", "
            + item.getStateText());
    }

    /** Cell factory without a lambda, so the AP CSA subset stays satisfied. */
    static final class Factory
            implements Callback<ListView<IntegrationEntry>, ListCell<IntegrationEntry>> {

        public ListCell<IntegrationEntry> call(ListView<IntegrationEntry> list) {
            return new IntegrationEntryCell();
        }
    }
}
