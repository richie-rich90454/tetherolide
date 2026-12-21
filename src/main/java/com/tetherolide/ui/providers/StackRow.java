package com.tetherolide.ui.providers;

import java.util.ArrayList;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Swaps a horizontal row for a vertical stack below the compact threshold. */
final class StackRow {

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
        boolean stack = ProvidersView.stacked(width);
        if (stack == this.narrow) {
            return;
        }
        // why: reparenting drops focus; restore it once the children have moved.
        Node focused = this.host.getScene() == null
            ? null : this.host.getScene().getFocusOwner();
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
        if (focused != null && contains(focused)) {
            focused.requestFocus();
        }
    }

    private boolean contains(Node node) {
        Node current = node;
        while (current != null) {
            if (current == this.host) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }
}
