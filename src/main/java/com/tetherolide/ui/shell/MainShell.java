package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.agents.AgentsView;
import com.tetherolide.ui.chat.ChatView;
import com.tetherolide.ui.edit.EditView;
import com.tetherolide.ui.integrations.IntegrationsView;
import com.tetherolide.ui.library.LibraryView;
import com.tetherolide.ui.models.ModelsView;
import com.tetherolide.ui.providers.ProvidersView;
import com.tetherolide.ui.settings.SettingsView;
import com.tetherolide.ui.usage.UsageView;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Application shell with keyboard-accessible environment navigation. */
public class MainShell {

    private final AppState state;
    private final BorderPane root = new BorderPane();
    private final StackPane center = new StackPane();
    private final Label status = new Label("Ready");

    public MainShell(AppState stateValue) {
        this.state = stateValue;
        build();
    }

    public Parent root() {
        return root;
    }

    private void build() {
        ToolBar toolbar = new ToolBar();
        Label title = new Label("TETHEROLIDE");
        title.getStyleClass().add("app-title");
        toolbar.getItems().add(title);
        toolbar.getItems().add(new Separator());
        toolbar.getItems().add(new Label("Local-first AI workspace"));

        ListView<String> navigation = new ListView<String>(FXCollections.observableArrayList(
            "Chat", "Edit", "Agents", "Models", "Library", "Providers",
            "Integrations", "Usage", "Diagnostics", "Settings"));
        navigation.setPrefWidth(190);
        navigation.getSelectionModel().select(0);
        navigation.getSelectionModel().selectedItemProperty()
            .addListener(new NavigationListener());

        VBox left = new VBox(navigation);
        VBox.setVgrow(navigation, Priority.ALWAYS);

        HBox footer = new HBox(status);
        footer.getStyleClass().add("status-bar");
        footer.setAlignment(Pos.CENTER_LEFT);

        center.getStyleClass().add("content-area");
        root.setTop(toolbar);
        root.setLeft(left);
        root.setCenter(center);
        root.setBottom(footer);
        select("Chat");
    }

    private void select(String name) {
        if (name == null) {
            return;
        }
        center.getChildren().setAll(view(name));
        status.setText(name + " environment");
    }

    private Parent view(String name) {
        if ("Chat".equals(name)) {
            return new ChatView(state).root();
        }
        if ("Edit".equals(name)) {
            return new EditView(state).root();
        }
        if ("Agents".equals(name)) {
            return new AgentsView(state).root();
        }
        if ("Models".equals(name)) {
            return new ModelsView(state).root();
        }
        if ("Library".equals(name)) {
            return new LibraryView(state).root();
        }
        if ("Providers".equals(name)) {
            return new ProvidersView(state).root();
        }
        if ("Integrations".equals(name)) {
            return new IntegrationsView(state).root();
        }
        if ("Usage".equals(name)) {
            return new UsageView(state).root();
        }
        if ("Diagnostics".equals(name)) {
            return new com.tetherolide.ui.diagnostics.DiagnosticsView(state).root();
        }
        if ("Settings".equals(name)) {
            return new SettingsView(state).root();
        }
        return new Label("Unknown environment: " + name);
    }

    private class NavigationListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            select(newValue);
        }
    }
}
