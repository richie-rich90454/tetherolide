package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.AccessibleActions;
import com.tetherolide.ui.accessibility.FocusDisposer;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.chat.ChatView;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.ui.usage.UsageView;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Application navigation and one cached work surface. */
public final class MainShell {

    // Keep this order aligned with the established Ctrl/Meta+1…0 route shortcuts.
    private static final String[] NAMES = {
        "Chat", "Edit", "Agents", "Models", "Library", "Providers",
        "Integrations", "Usage", "Data", "Diagnostics", "Settings"
    };

    private static final String[] ICONS = {
        "chat", "edit", "agents", "models", "library", "providers",
        "integrations", "usage", "folder", "diagnostics", "settings"
    };

    private static final String[] PRIMARY_NAMES = {
        "Chat", "Edit", "Library", "Providers", "Integrations", "Settings"
    };

    private final AppState state;
    private final BorderPane root = new BorderPane();
    private final StackPane content = new StackPane();
    private final ToggleGroup navigationGroup = new ToggleGroup();
    private final HBox navigation = new HBox(3);
    private final ScrollPane navigationViewport = new ScrollPane(navigation);
    private final MenuButton moreMenu = new MenuButton("More");
    private final Button themeButton = Ui.iconButton("theme", "Toggle light and dark theme",
        "ghost-button", new ThemeHandler());
    private final Label sessionChip = new Label();
    private final Map<String, Parent> cache = new HashMap<String, Parent>();
    private final Map<String, ToggleButton> primaryButtons =
        new HashMap<String, ToggleButton>();
    private final List<FocusDisposer> focusDisposers = new ArrayList<FocusDisposer>();
    private ChatView chatView;
    private UsageView usageView;
    private String currentView = "Chat";

    public MainShell(AppState stateValue) {
        this.state = stateValue;
        build();
    }

    public Parent root() {
        return root;
    }

    public void show(String name) {
        String route = canonicalName(name);
        ToggleButton target = primaryButtons.get(route);
        if (target != null) {
            boolean alreadySelected = navigationGroup.getSelectedToggle() == target;
            navigationGroup.selectToggle(target);
            moreMenu.getStyleClass().remove("nav-selected");
            if (alreadySelected) {
                select(route);
            }
            return;
        }
        navigationGroup.selectToggle(null);
        if (indexOf(route) >= 0) {
            moreMenu.getStyleClass().add("nav-selected");
            select(route);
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
        root.setCenter(content);
        content.getStyleClass().add("content-surface");
        navigation.getStyleClass().add("nav-group");
        moreMenu.getStyleClass().add("nav-more");
        sessionChip.getStyleClass().add("session-facts");
        moreMenu.setTooltip(new Tooltip("More workspaces"));
        addSecondaryMenuItems();
        navigationGroup.selectedToggleProperty().addListener(new NavigationListener());
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new SceneRemovalListener());
        select("Chat");
        navigationGroup.selectToggle(primaryButtons.get("Chat"));
    }

    private Parent header() {
        for (int index = 0; index < PRIMARY_NAMES.length; index++) {
            String route = PRIMARY_NAMES[index];
            ToggleButton button = new ToggleButton(displayName(route),
                AppIcons.create(iconFor(route)));
            button.getStyleClass().add("nav-button");
            button.setUserData(route);
            button.setToggleGroup(navigationGroup);
            button.setTooltip(new Tooltip(displayName(route)));
            focusDisposers.add(FocusSupport.install(button,
                displayName(route) + " workspace"));
            navigation.getChildren().add(button);
            primaryButtons.put(route, button);
        }

        navigationViewport.setFitToHeight(true);
        navigationViewport.setFitToWidth(false);
        navigationViewport.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        navigationViewport.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        navigationViewport.setPannable(true);
        navigationViewport.setMinWidth(0);
        navigationViewport.setPrefViewportHeight(42);
        navigationViewport.getStyleClass().add("scroll-pane");

        FocusSupport.install(moreMenu, "Additional workspaces");
        FocusSupport.install(themeButton, "Toggle light and dark theme");
        themeButton.addEventFilter(KeyEvent.KEY_PRESSED,
            AccessibleActions.activate(new ThemeActivator()));
        themeButton.addEventFilter(KeyEvent.KEY_PRESSED,
            AccessibleActions.cancel(new ReturnFocusToChat()));

        HBox header = new HBox(12, navigationViewport, moreMenu, Ui.spacer(),
            sessionChip, themeButton);
        header.getStyleClass().add("top-bar");
        header.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(navigationViewport, Priority.NEVER);
        return header;
    }

    private void addSecondaryMenuItems() {
        String[] secondary = {"Agents", "Models", "Usage", "Data", "Diagnostics"};
        for (int index = 0; index < secondary.length; index++) {
            final String route = secondary[index];
            MenuItem item = new MenuItem(route, AppIcons.create(iconFor(route)));
            item.setOnAction(new javafx.event.EventHandler<javafx.event.ActionEvent>() {
                public void handle(javafx.event.ActionEvent event) {
                    show(route);
                }
            });
            moreMenu.getItems().add(item);
        }
    }

    private String canonicalName(String name) {
        return "Tools".equals(name) ? "Integrations" : name;
    }

    private String displayName(String route) {
        return "Integrations".equals(route) ? "Tools" : route;
    }

    private String iconFor(String route) {
        int index = indexOf(route);
        return index < 0 ? "folder" : ICONS[index];
    }

    private void select(String name) {
        if (name == null) {
            return;
        }
        currentView = name;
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
        int models = 0;
        List<com.tetherolide.domain.ProviderAccount> accounts = state.getProviders().listAccounts();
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
            return new com.tetherolide.ui.edit.EditView(state).root();
        }
        if ("Agents".equals(name)) {
            return new com.tetherolide.ui.agents.AgentsView(state).root();
        }
        if ("Models".equals(name)) {
            return new com.tetherolide.ui.models.ModelsView(state).root();
        }
        if ("Library".equals(name)) {
            return new com.tetherolide.ui.library.LibraryView(state).root();
        }
        if ("Providers".equals(name)) {
            return new com.tetherolide.ui.providers.ProvidersView(state).root();
        }
        if ("Integrations".equals(name)) {
            return new com.tetherolide.ui.integrations.IntegrationsView(state).root();
        }
        if ("Usage".equals(name)) {
            usageView = new UsageView(state);
            return usageView.root();
        }
        if ("Data".equals(name)) {
            return new com.tetherolide.ui.data.DataView(state).root();
        }
        if ("Diagnostics".equals(name)) {
            return new com.tetherolide.ui.diagnostics.DiagnosticsView(state).root();
        }
        if ("Settings".equals(name)) {
            return new com.tetherolide.ui.settings.SettingsView(state).root();
        }
        return new javafx.scene.control.Label("Unknown workspace: " + name);
    }

    private class NavigationListener implements ChangeListener<Toggle> {
        public void changed(ObservableValue<? extends Toggle> source, Toggle oldValue,
                            Toggle newValue) {
            if (newValue != null && newValue.getUserData() instanceof String) {
                show((String) newValue.getUserData());
            }
        }
    }

    private class ThemeHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            ThemeManager.toggle(root.getScene(), state);
        }
    }

    private class ThemeActivator implements Runnable {
        public void run() {
            themeButton.fire();
        }
    }

    private class ReturnFocusToChat implements Runnable {
        public void run() {
            ToggleButton button = primaryButtons.get("Chat");
            if (button != null) {
                button.requestFocus();
            }
        }
    }

    private class ResponsiveListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            double width = newValue.doubleValue();
            boolean compact = width < 820;
            if (compact && !root.getTop().getStyleClass().contains("compact")) {
                root.getTop().getStyleClass().add("compact");
            } else if (!compact) {
                root.getTop().getStyleClass().remove("compact");
            }
            sessionChip.setVisible(width >= 1020);
            sessionChip.setManaged(width >= 1020);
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
