package com.tetherolide.ui.notifications;

import com.tetherolide.ui.accessibility.FocusSupport;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;

/**
 * Bell button with an unread badge and a popup list. Opening the popup marks
 * every entry read. All methods must be called on the JavaFX thread.
 */
public final class NotificationBell {

    private static final DateTimeFormatter TIME_FORMAT =
        DateTimeFormatter.ofPattern("HH:mm");
    private static final int POPUP_WIDTH = 320;

    private final NotificationCenter center;
    private final StackPane root = new StackPane();
    private final Button button = new Button();
    private final Label badge = new Label();
    private final ContextMenu menu = new ContextMenu();

    public NotificationBell(NotificationCenter centerValue) {
        this.center = centerValue;
        button.setGraphic(bellIcon());
        button.getStyleClass().add("icon-button");
        button.setTooltip(new Tooltip("Notifications"));
        button.setOnAction(new OpenHandler());
        FocusSupport.install(button, "Notifications");
        badge.getStyleClass().add("notification-badge");
        badge.setMouseTransparent(true);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        StackPane.setMargin(badge, new Insets(2, 2, 0, 0));
        root.getChildren().add(button);
        root.getChildren().add(badge);
        refresh();
    }

    public Node node() {
        return root;
    }

    /** Re-reads the center and updates the badge and accessible help text. */
    public void refresh() {
        int unread = center.unreadCount();
        boolean hasUnread = unread > 0;
        badge.setVisible(hasUnread);
        badge.setManaged(hasUnread);
        badge.setText(unread > 99 ? "99+" : Integer.toString(unread));
        button.setAccessibleHelp(unread + " unread notifications");
        // The badge is decorative, so the count also belongs in the bell's own name.
        button.setAccessibleText(unread == 0 ? "Notifications, no unread"
            : "Notifications, " + unread + " unread");
        button.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }

    private void rebuildMenu() {
        menu.getItems().clear();
        List<Notification> items = center.list();
        if (items.isEmpty()) {
            MenuItem empty = new MenuItem("No notifications");
            empty.setDisable(true);
            menu.getItems().add(empty);
            return;
        }
        for (int index = 0; index < items.size(); index++) {
            CustomMenuItem item = new CustomMenuItem(entryView(items.get(index)), false);
            menu.getItems().add(item);
        }
        MenuItem clear = new MenuItem("Clear all");
        clear.setOnAction(new ClearHandler());
        menu.getItems().add(clear);
    }

    private Node entryView(Notification entry) {
        VBox box = new VBox(3);
        box.setPrefWidth(POPUP_WIDTH);
        box.setPadding(new Insets(4, 6, 4, 6));

        Label severity = new Label(severityName(entry.getSeverity()));
        severity.getStyleClass().add(severityStyle(entry.getSeverity()));
        Label title = new Label(entry.getTitle());
        title.getStyleClass().add("card-title");
        title.setWrapText(true);
        HBox heading = new HBox(7, severity, title);
        heading.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().add(heading);

        if (entry.getDetail().length() > 0) {
            Label detail = new Label(entry.getDetail());
            detail.getStyleClass().add("label-muted");
            detail.setWrapText(true);
            box.getChildren().add(detail);
        }

        String meta = TIME_FORMAT.format(
            Instant.ofEpochMilli(entry.getTimestamp()).atZone(ZoneId.systemDefault()));
        if (entry.hasWorkspace()) {
            meta = entry.getWorkspace() + " - " + meta;
        }
        Label footer = new Label(meta);
        footer.getStyleClass().add("card-hint");
        box.getChildren().add(footer);
        // CustomMenuItem content is not focusable, so each entry names itself.
        box.setAccessibleText(severityName(entry.getSeverity()) + ": " + entry.getTitle()
            + (entry.getDetail().length() == 0 ? "" : ". " + entry.getDetail())
            + ". " + meta);
        return box;
    }

    private String severityName(NotificationSeverity severity) {
        if (severity == NotificationSeverity.ERROR) {
            return "Error";
        }
        if (severity == NotificationSeverity.WARNING) {
            return "Warning";
        }
        if (severity == NotificationSeverity.SUCCESS) {
            return "Done";
        }
        return "Info";
    }

    private String severityStyle(NotificationSeverity severity) {
        if (severity == NotificationSeverity.ERROR) {
            return "status-error";
        }
        if (severity == NotificationSeverity.SUCCESS) {
            return "status-success";
        }
        if (severity == NotificationSeverity.WARNING) {
            return "chip";
        }
        return "label-muted";
    }

    /** A small original bell drawn with shapes, matching the other line icons. */
    private Node bellIcon() {
        Group group = new Group();
        group.getStyleClass().add("icon");
        Arc dome = new Arc(10, 9, 6, 6, 0, 180);
        dome.setType(ArcType.OPEN);
        dome.getStyleClass().add("icon-stroke");
        Line left = new Line(4, 9, 4, 14);
        left.getStyleClass().add("icon-stroke");
        Line right = new Line(16, 9, 16, 14);
        right.getStyleClass().add("icon-stroke");
        Line base = new Line(3, 14, 17, 14);
        base.getStyleClass().add("icon-stroke");
        Circle clapper = new Circle(10, 16, 1.5);
        clapper.getStyleClass().add("icon-fill");
        group.getChildren().add(dome);
        group.getChildren().add(left);
        group.getChildren().add(right);
        group.getChildren().add(base);
        group.getChildren().add(clapper);
        return group;
    }

    private class OpenHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            center.markAllRead();
            refresh();
            rebuildMenu();
            menu.show(button, Side.BOTTOM, 0, 4);
        }
    }

    private class ClearHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            center.clear();
            refresh();
            menu.hide();
        }
    }
}
