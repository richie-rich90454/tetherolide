package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.accessibility.AccessibleActions;
import com.tetherolide.ui.accessibility.FocusDisposer;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.accessibility.Shortcuts;
import com.tetherolide.ui.agents.AgentsView;
import com.tetherolide.ui.chat.ChatView;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.diagnostics.DiagnosticsView;
import com.tetherolide.ui.edit.EditView;
import com.tetherolide.ui.integrations.IntegrationsView;
import com.tetherolide.ui.library.LibraryView;
import com.tetherolide.ui.models.ModelsView;
import com.tetherolide.ui.providers.ProvidersView;
import com.tetherolide.ui.settings.SettingsView;
import com.tetherolide.ui.usage.UsageView;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Codex-style shell: icon rail, contextual header, and one cached content surface. */
public final class MainShell {

    private static final String[] NAMES = {
        "Chat", "Edit", "Agents", "Models", "Library", "Providers",
        "Integrations", "Usage", "Data", "Diagnostics", "Settings"
    };

    private static final String[] ICONS = {
        "chat", "edit", "agents", "models", "library", "providers",
        "integrations", "usage", "folder", "diagnostics", "settings"
    };

    private static final String[] SUBTITLES = {
        "Converse with any compatible model",
        "Delegate real work to the native agent",
        "Runs, checkpoints and recovery",
        "Discover and compare model capabilities",
        "Search everything you have discussed",
        "Accounts, endpoints and model discovery",
        "Optional harnesses, MCP and plugins",
        "Tokens and prompt-cache accounting",
        "Backup, restore guidance and export",
        "Live application health",
        "Local preferences and data location"
    };

    private final AppState state;
    private final BorderPane root = new BorderPane();
    private final StackPane content = new StackPane();
    private final Label sessionChip = Ui.chip("Active runs: 0  -  Models: 0");
    private final Map<String, Parent> cache = new HashMap<String, Parent>();
    private final VBox rail = new VBox(4);
    private final Label environment = new Label("Chat");
    private final Label subtitle = new Label(SUBTITLES[0]);
    private final ToggleGroup navigationGroup = new ToggleGroup();
    private final List<FocusDisposer> focusDisposers = new ArrayList<FocusDisposer>();
    private String currentView = "Chat";
    private ChatView chatView;
    private UsageView usageView;
    private ToggleButton chatButton;

    public MainShell(AppState stateValue) {
        this.state = stateValue;
        build();
    }

    public Parent root() {
        return root;
    }

    public void show(String name) {
        select(name);
        javafx.scene.control.Toggle toggle = navigationGroup.getSelectedToggle();
        if (toggle instanceof ToggleButton && !name.equals(toggle.getUserData())) {
            navigationGroup.selectToggle(null);
        }
    }

    public void newChat() {
        show("Chat");
        if (chatView != null) {
            chatView.newConversation();
        }
    }

    private void build() {
        root.getStyleClass().add("app-root");
        root.setTop(header());
        root.setLeft(rail());
        root.setCenter(content);
        root.setBottom(footer());
        content.getStyleClass().add("content-surface");
        rail.getStyleClass().add("rail");
        select("Chat");
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new SceneRemovalListener());
    }

    private Parent header() {
        HBox brand = new HBox(10);
        brand.setAlignment(Pos.CENTER_LEFT);
        Label mark = new Label("T");
        mark.getStyleClass().add("brand-mark");
        Label name = new Label("Tetherolide");
        name.getStyleClass().add("brand-name");
        brand.getChildren().addAll(mark, name);

        VBox titles = new VBox(2, environment, subtitle);
        titles.getStyleClass().add("header-titles");
        environment.getStyleClass().add("environment-title");
        subtitle.getStyleClass().add("environment-subtitle");

        Label local = Ui.chip("Local-first");
        local.getStyleClass().add("status-chip");
        com.tetherolide.platform.RuntimeInfo runtime =
            com.tetherolide.platform.RuntimeInfo.capture();
        local.setTooltip(new Tooltip("Runtime " + runtime.getJvmVersion() + " ("
            + runtime.getJvmVendor() + "), " + runtime.getProcessorCount()
            + " processors, JavaFX " + runtime.getJavafxPlatform()));
        Button theme = Ui.iconButton("theme", "Toggle light and dark theme",
            "ghost-button", new ThemeHandler());
        FocusSupport.install(theme, "Toggle light and dark theme");
        // Filters consume Enter/Space and Escape so the button's own behavior cannot fire twice.
        theme.addEventFilter(KeyEvent.KEY_PRESSED,
            AccessibleActions.activate(new ThemeActivator(theme)));
        theme.addEventFilter(KeyEvent.KEY_PRESSED,
            AccessibleActions.cancel(new ReturnFocusToChat()));
        HBox header = new HBox(16, brand, titles, Ui.spacer(), local, theme);
        header.getStyleClass().add("top-bar");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private Parent rail() {
        rail.setPrefWidth(64);
        rail.setMinWidth(56);
        for (int index = 0; index < NAMES.length; index++) {
            if (index == 3 || index == 10) {
                rail.getChildren().add(separator());
            }
            ToggleButton button = new ToggleButton("", AppIcons.create(ICONS[index]));
            button.getStyleClass().add("rail-button");
            button.setTooltip(new Tooltip(NAMES[index]));
            button.setUserData(NAMES[index]);
            button.setToggleGroup(navigationGroup);
            button.setPrefSize(48, 44);
            focusDisposers.add(FocusSupport.install(button, NAMES[index] + " environment"));
            if (index == 0) {
                chatButton = button;
            }
            rail.getChildren().add(button);
        }
        navigationGroup.selectedToggleProperty().addListener(new RailSelectionListener());
        return rail;
    }

    private Region separator() {
        Region divider = new Region();
        divider.getStyleClass().add("rail-divider");
        divider.setPrefHeight(1);
        return divider;
    }

    private Parent footer() {
        Label hint = new Label("Local data  -  no telemetry  -  "
            + Shortcuts.displayName() + "+Enter to send");
        hint.getStyleClass().add("footer-hint");
        HBox footer = new HBox(12, sessionChip, Ui.spacer(), hint);
        footer.getStyleClass().add("status-bar");
        footer.setAlignment(Pos.CENTER_LEFT);
        return footer;
    }

    private void select(String name) {
        if (name == null) {
            return;
        }
        // Rail buttons outlive view swaps, so their focus listeners stay registered.
        currentView = name;
        environment.setText(name);
        int index = indexOf(name);
        if (index >= 0) {
            subtitle.setText(SUBTITLES[index]);
        }
        Parent view = cache.get(name);
        if (view == null) {
            view = createView(name);
            cache.put(name, view);
        }
        content.getChildren().setAll(view);
        if ("Usage".equals(name) && usageView != null) {
            usageView.refresh();
        }
        refreshFooter();
    }

    public void refreshFooter() {
        List<ProviderAccount> accounts = state.getProviders().listAccounts();
        int models = 0;
        for (int index = 0; index < accounts.size(); index++) {
            models += state.getProviders().models(accounts.get(index).getId()).size();
        }
        sessionChip.setText("Active runs: " + state.getAgents().activeCount()
            + "  -  Models: " + models);
    }

    private int indexOf(String name) {
        for (int index = 0; index < NAMES.length; index++) {
            if (NAMES[index].equals(name)) {
                return index;
            }
        }
        return -1;
    }

    private Parent createView(String name) {
        if ("Chat".equals(name)) {
            chatView = new ChatView(state);
            return chatView.root();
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
            usageView = new UsageView(state);
            return usageView.root();
        }
        if ("Data".equals(name)) {
            return new com.tetherolide.ui.data.DataView(state).root();
        }
        if ("Diagnostics".equals(name)) {
            return new DiagnosticsView(state).root();
        }
        if ("Settings".equals(name)) {
            return new SettingsView(state).root();
        }
        return new Label("Unknown environment: " + name);
    }

    private class RailSelectionListener implements ChangeListener<Toggle> {
        public void changed(ObservableValue<? extends Toggle> source, Toggle oldValue,
                            Toggle newValue) {
            if (newValue != null && newValue.getUserData() instanceof String) {
                select((String) newValue.getUserData());
            }
        }
    }

    private class ThemeHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            javafx.scene.Scene scene = root.getScene();
            if (scene == null) {
                return;
            }
            String light = getClass().getResource("/styles/light.css").toExternalForm();
            boolean isLight = scene.getStylesheets().contains(light);
            state.setTheme(isLight ? "dark" : "light");
            if (isLight) {
                scene.getStylesheets().remove(light);
            } else {
                scene.getStylesheets().add(light);
            }
        }
    }

    private class ThemeActivator implements Runnable {
        private final Button themeButton;

        ThemeActivator(Button target) {
            this.themeButton = target;
        }

        public void run() {
            themeButton.fire();
        }
    }

    private class ReturnFocusToChat implements Runnable {
        public void run() {
            if (chatButton != null) {
                chatButton.requestFocus();
            }
        }
    }

    private class ResponsiveListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            double width = newValue.doubleValue();
            rail.setPrefWidth(width < 720 ? 56 : 64);
            subtitle.setVisible(width >= 860);
            subtitle.setManaged(width >= 860);
        }
    }

    private class SceneRemovalListener implements ChangeListener<Scene> {
        public void changed(ObservableValue<? extends Scene> source, Scene oldScene,
                            Scene newScene) {
            if (oldScene != null && newScene == null) {
                for (int index = 0; index < focusDisposers.size(); index++) {
                    focusDisposers.get(index).dispose();
                }
                focusDisposers.clear();
            }
        }
    }
}
