package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusDisposer;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.accessibility.Shortcuts;
import com.tetherolide.ui.chat.ChatView;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.notifications.NotificationBell;
import com.tetherolide.ui.notifications.NotificationCenter;
import com.tetherolide.ui.notifications.NotificationSeverity;
import com.tetherolide.ui.palette.CommandPalette;
import com.tetherolide.ui.palette.PaletteActions;
import com.tetherolide.ui.palette.PaletteEntry;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.ui.usage.UsageView;
import com.tetherolide.update.UpdateCheckResult;
import com.tetherolide.update.UpdateNotice;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
    private final MenuBar menuBar = new MenuBar();
    // Access order keeps the most recently shown workspace at the end.
    private final LinkedHashMap<String, Parent> cache =
        new LinkedHashMap<String, Parent>(8, 0.75f, true);
    private final Map<String, ToggleButton> primaryButtons =
        new HashMap<String, ToggleButton>();
    private final Map<String, RadioMenuItem> routeItems =
        new HashMap<String, RadioMenuItem>();
    private final List<FocusDisposer> focusDisposers = new ArrayList<FocusDisposer>();
    private final NotificationCenter notifications = new NotificationCenter();
    private final ShellMotion motion;
    private final ShellViewFactory views;
    private final ShellDialogs dialogs;
    // Bounded so long sessions cannot retain every workspace forever.
    private static final int MAX_CACHED_VIEWS = 3;
    private HBox headerBar;
    private HBox navigationCluster;
    private CheckMenuItem navigationToggle;
    private NotificationBell notificationBell;
    private ChatView chatView;
    private UsageView usageView;
    private CommandPalette palette;
    private String currentRoute = "Chat";
    // Providers can add or remove accounts and models, so dependent views reload.
    private boolean chatStale;
    private boolean modelsStale;

    public MainShell(AppState stateValue) {
        this.state = stateValue;
        this.motion = new ShellMotion(stateValue);
        this.views = new ShellViewFactory(stateValue);
        this.dialogs = new ShellDialogs(stateValue);
        build();
    }

    public Parent root() {
        return root;
    }

    public void show(String name) {
        String route = canonicalName(name);
        ToggleButton target = primaryButtons.get(route);
        if (target != null) {
            clearSecondaryLocation();
            boolean alreadySelected = navigationGroup.getSelectedToggle() == target;
            if (alreadySelected) {
                select(route);
            } else {
                // Selecting fires NavigationListener, which re-enters show().
                navigationGroup.selectToggle(target);
            }
            return;
        }
        navigationGroup.selectToggle(null);
        if (indexOf(route) >= 0) {
            markSecondaryLocation(route);
            select(route);
        }
    }

    /** Names the active overflow destination so the trigger never lies. */
    private void markSecondaryLocation(String route) {
        moreMenu.getStyleClass().add("nav-selected");
        moreMenu.setText(displayName(route));
        moreMenu.setGraphic(AppIcons.create(iconFor(route)));
        // why: the visible label changes, so the accessible name must follow it.
        moreMenu.setAccessibleText(displayName(route) + " workspace, in More");
    }

    private void clearSecondaryLocation() {
        moreMenu.getStyleClass().remove("nav-selected");
        moreMenu.setText("More");
        moreMenu.setGraphic(AppIcons.create("more"));
        moreMenu.setAccessibleText("More workspaces");
    }

    public void newChat() {
        show("Chat");
        if (chatView != null) {
            chatView.newConversation();
            motion.animate(content);
        }
    }

    private void build() {
        root.getStyleClass().add("app-root");
        buildMenus();
        VBox top = new VBox();
        top.getChildren().add(menuBar);
        top.getChildren().add(header());
        root.setTop(top);
        this.palette = new CommandPalette(state, new ShellPaletteActions());
        StackPane centerLayer = new StackPane(content, palette.overlay());
        root.setCenter(centerLayer);
        content.getStyleClass().add("content-surface");
        navigation.getStyleClass().add("nav-group");
        moreMenu.getStyleClass().add("nav-more");
        moreMenu.setGraphic(AppIcons.create("more"));
        moreMenu.setTooltip(new Tooltip("More workspaces"));
        addSecondaryMenuItems();
        postRecoveryNotices();
        navigationGroup.selectedToggleProperty().addListener(new NavigationListener());
        root.widthProperty().addListener(new ResponsiveListener());
        root.sceneProperty().addListener(new SceneLifecycleListener());
        motion.loadPreference();
        show("Chat");
    }

    private void buildMenus() {
        menuBar.getStyleClass().add("app-menu-bar");

        Menu file = menu("File");
        file.getItems().add(newMenuItem("New Chat", "Shortcut+N", "new-chat"));
        file.getItems().add(new SeparatorMenuItem());
        file.getItems().add(newMenuItem("Export Data...", new ExportHandler()));
        file.getItems().add(newMenuItem("Import Data...", new ImportHandler()));
        file.getItems().add(new SeparatorMenuItem());
        file.getItems().add(newMenuItem("Quit", "Shortcut+Q", "quit"));

        Menu edit = menu("Edit");
        edit.getItems().add(newMenuItem("Command Palette...", "Shortcut+K", "open-palette"));
        edit.getItems().add(new SeparatorMenuItem());
        edit.getItems().add(newMenuItem("Toggle Theme", "toggle-theme"));
        edit.getItems().add(newMenuItem("Clear Notifications", "clear-notifications"));

        Menu view = menu("View");
        view.getItems().add(workspaceMenu());
        view.getItems().add(new SeparatorMenuItem());
        navigationToggle = new CheckMenuItem("Show Navigation Bar");
        navigationToggle.setSelected(true);
        navigationToggle.setOnAction(new NavigationVisibilityHandler());
        view.getItems().add(navigationToggle);
        view.getItems().add(newMenuItem("Refresh View", "F5", "refresh-view"));

        Menu tools = menu("Tools");
        MenuItem settings = newMenuItem("Settings", "open-settings");
        settings.setAccelerator(new javafx.scene.input.KeyCodeCombination(
            KeyCode.COMMA, KeyCombination.SHORTCUT_DOWN));
        tools.getItems().add(settings);
        tools.getItems().add(newMenuItem("Check for Updates...", "check-updates"));

        Menu window = menu("Window");
        MenuItem minimize = newMenuItem("Minimize", "minimize");
        MenuItem maximize = newMenuItem("Maximize", "maximize");
        MenuItem fullScreen = newMenuItem("Full Screen", "F11", "full-screen");
        // Window commands only apply once the shell is attached to a window.
        minimize.disableProperty().bind(root.sceneProperty().isNull());
        maximize.disableProperty().bind(root.sceneProperty().isNull());
        fullScreen.disableProperty().bind(root.sceneProperty().isNull());
        window.getItems().add(minimize);
        window.getItems().add(maximize);
        window.getItems().add(new SeparatorMenuItem());
        window.getItems().add(fullScreen);

        Menu help = menu("Help");
        help.getItems().add(newMenuItem("About Tetherolide", new AboutHandler()));
        help.getItems().add(newMenuItem("Keyboard Shortcuts", new ShortcutsHandler()));

        menuBar.getMenus().add(file);
        menuBar.getMenus().add(edit);
        menuBar.getMenus().add(view);
        menuBar.getMenus().add(tools);
        menuBar.getMenus().add(window);
        menuBar.getMenus().add(help);
        menuBar.setUseSystemMenuBar(isMac());
    }

    /** A top-level menu with a mnemonic; macOS hides the underline automatically. */
    private Menu menu(String label) {
        Menu menu = new Menu("_" + label);
        menu.setMnemonicParsing(true);
        return menu;
    }

    private Menu workspaceMenu() {
        Menu workspaces = new Menu("Workspaces");
        workspaces.setMnemonicParsing(true);
        ToggleGroup routeGroup = new ToggleGroup();
        for (int index = 0; index < NAMES.length; index++) {
            String route = NAMES[index];
            RadioMenuItem item = new RadioMenuItem(displayName(route));
            item.setToggleGroup(routeGroup);
            item.setOnAction(new RouteHandler(route));
            if (index < 10) {
                item.setAccelerator(KeyCombination.keyCombination(
                    "Shortcut+" + shortcutKey(index)));
            }
            routeItems.put(route, item);
            workspaces.getItems().add(item);
        }
        return workspaces;
    }

    private String shortcutKey(int index) {
        return index == 9 ? "0" : Integer.toString(index + 1);
    }

    private MenuItem newMenuItem(String label, EventHandler<ActionEvent> handler) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(handler);
        return item;
    }

    private MenuItem newMenuItem(String label, String commandId) {
        return newMenuItem(label, new CommandHandler(commandId));
    }

    private MenuItem newMenuItem(String label, String accelerator, String commandId) {
        MenuItem item = newMenuItem(label, new CommandHandler(commandId));
        item.setAccelerator(KeyCombination.keyCombination(accelerator));
        return item;
    }

    private boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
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
        // The group is one Tab stop; Left/Right move focus inside it.
        navigation.addEventFilter(KeyEvent.KEY_PRESSED, new RovingNavigationHandler());

        navigationViewport.setFitToHeight(true);
        navigationViewport.setFitToWidth(false);
        navigationViewport.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        navigationViewport.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        navigationViewport.setPannable(true);
        navigationViewport.setMinWidth(0);
        navigationViewport.setPrefViewportHeight(40);
        navigationViewport.getStyleClass().add("scroll-pane");

        FocusSupport.install(moreMenu, "More workspaces");
        notificationBell = new NotificationBell(notifications);
        navigationCluster = new HBox(0, navigationViewport, moreMenu);
        navigationCluster.getStyleClass().add("nav-cluster");
        navigationCluster.setAlignment(Pos.CENTER_LEFT);
        HBox commandBar = new HBox(2, notificationBell.node());
        commandBar.getStyleClass().add("command-bar");
        commandBar.setAlignment(Pos.CENTER_RIGHT);
        headerBar = new HBox(8, navigationCluster, Ui.spacer(), commandBar);
        headerBar.getStyleClass().add("top-bar");
        headerBar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(navigationViewport, Priority.NEVER);
        return headerBar;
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
        // Older entry points may still pass the retired "Tools" label.
        return "Tools".equals(name) ? "Integrations" : name;
    }

    static String displayName(String route) {
        return route == null ? "" : route;
    }

    /** Views whose data comes from the Providers workspace. */
    static boolean isProviderDependent(String route) {
        return "Chat".equals(route) || "Models".equals(route);
    }

    private String iconFor(String route) {
        int index = indexOf(route);
        return index < 0 ? "folder" : ICONS[index];
    }

    private void select(String name) {
        if (name == null) {
            return;
        }
        currentRoute = name;
        RadioMenuItem routeItem = routeItems.get(name);
        if (routeItem != null) {
            routeItem.setSelected(true);
        }
        if ("Providers".equals(name)) {
            chatStale = true;
            modelsStale = true;
        }
        if (isProviderDependent(name)) {
            if ("Chat".equals(name) && chatStale) {
                chatStale = false;
                if (chatView != null) {
                    chatView.refreshOnShow();
                }
            } else if ("Models".equals(name) && modelsStale) {
                // Models has no public refresh hook, so rebuild the cached view.
                modelsStale = false;
                cache.remove(name);
            }
        }
        Parent view = cache.get(name);
        if (view == null) {
            view = createViewSafely(name);
            cache.put(name, view);
        }
        // why: the first workspace must keep its own startup focus, not be hijacked.
        boolean replacing = content.getChildren().size() > 0;
        content.getChildren().setAll(view);
        evictOldViews(name);
        if ("Usage".equals(name) && usageView != null) {
            usageView.refresh();
        }
        motion.animate(view);
        if (replacing) {
            focusFirstControl(view);
        }
    }

    /** Moves focus into the new workspace so keyboard users are not stranded. */
    private void focusFirstControl(Parent view) {
        Scene scene = root.getScene();
        Node owner = scene == null ? null : scene.getFocusOwner();
        if (isNavigationControl(owner)) {
            return;
        }
        Node target = firstFocusable(view);
        if (target != null) {
            Platform.runLater(new FocusTask(target));
        }
    }

    private boolean isNavigationControl(Node node) {
        return node != null && (node.getStyleClass().contains("nav-button")
            || node.getStyleClass().contains("nav-more"));
    }

    private static Node firstFocusable(Node node) {
        if (node == null || !node.isVisible()) {
            return null;
        }
        if (node.isFocusTraversable() && isMeaningful(node)) {
            return node;
        }
        if (node instanceof Parent) {
            List<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int index = 0; index < children.size(); index++) {
                Node found = firstFocusable(children.get(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Panes that only host content are skipped in favour of a real control. */
    private static boolean isMeaningful(Node node) {
        return !(node instanceof ScrollPane) && !(node instanceof SplitPane)
            && !(node instanceof TabPane);
    }

    private static final class FocusTask implements Runnable {
        private final Node target;

        FocusTask(Node targetValue) {
            this.target = targetValue;
        }

        public void run() {
            this.target.requestFocus();
        }
    }

    private void updateRovingTabStop() {
        Node stop = null;
        Toggle selected = navigationGroup.getSelectedToggle();
        if (selected instanceof Node) {
            stop = (Node) selected;
        }
        if (stop == null && navigation.getChildren().size() > 0) {
            stop = navigation.getChildren().get(0);
        }
        for (int index = 0; index < navigation.getChildren().size(); index++) {
            Node child = navigation.getChildren().get(index);
            child.setFocusTraversable(child == stop);
        }
    }

    /** Drops the least recently shown workspaces beyond the cache bound. */
    private void evictOldViews(String currentName) {
        while (cache.size() > MAX_CACHED_VIEWS) {
            String oldest = null;
            for (String key : cache.keySet()) {
                oldest = key;
                break;
            }
            if (oldest == null || oldest.equals(currentName)) {
                return;
            }
            cache.remove(oldest);
            release(oldest);
        }
    }

    /** Clears the extra references that would otherwise keep an evicted view alive. */
    private void release(String name) {
        if ("Chat".equals(name)) {
            chatView = null;
        } else if ("Usage".equals(name)) {
            usageView = null;
        }
    }

    private void clearViews() {
        cache.clear();
        chatView = null;
        usageView = null;
    }

    private void refreshCurrentView() {
        String route = currentRoute;
        cache.remove(route);
        release(route);
        select(route);
    }

    private void runCommand(String commandId) {
        if (runChatCommand(commandId) || runViewCommand(commandId)
                || runWindowCommand(commandId) || runSystemCommand(commandId)) {
            return;
        }
    }

    private boolean runChatCommand(String commandId) {
        if ("new-chat".equals(commandId)) {
            newChat();
            return true;
        }
        if ("open-palette".equals(commandId)) {
            if (palette != null) {
                palette.open();
            }
            return true;
        }
        if ("toggle-theme".equals(commandId)) {
            ThemeManager.toggle(root.getScene(), state);
            return true;
        }
        if ("refresh-view".equals(commandId)) {
            refreshCurrentView();
            return true;
        }
        return false;
    }

    private boolean runViewCommand(String commandId) {
        if ("open-settings".equals(commandId)) {
            show("Settings");
            return true;
        }
        if ("check-updates".equals(commandId)) {
            checkForUpdates();
            return true;
        }
        if ("toggle-navigation".equals(commandId)) {
            if (navigationToggle != null) {
                navigationToggle.setSelected(!navigationToggle.isSelected());
            }
            applyNavigationVisibility();
            return true;
        }
        return false;
    }

    private boolean runWindowCommand(String commandId) {
        if ("full-screen".equals(commandId)) {
            toggleFullScreen();
            return true;
        }
        if ("minimize".equals(commandId)) {
            minimizeWindow();
            return true;
        }
        if ("maximize".equals(commandId)) {
            maximizeWindow();
            return true;
        }
        return false;
    }

    private boolean runSystemCommand(String commandId) {
        if ("clear-notifications".equals(commandId)) {
            notifications.clear();
            refreshNotifications();
            return true;
        }
        if ("quit".equals(commandId)) {
            Platform.exit();
            return true;
        }
        return false;
    }

    private void minimizeWindow() {
        Stage stage = stage();
        if (stage != null) {
            stage.setIconified(true);
        }
    }

    private void maximizeWindow() {
        Stage stage = stage();
        if (stage != null) {
            stage.setMaximized(!stage.isMaximized());
        }
    }

    private void applyNavigationVisibility() {
        if (navigationCluster == null || navigationToggle == null) {
            return;
        }
        boolean visible = navigationToggle.isSelected();
        navigationCluster.setVisible(visible);
        navigationCluster.setManaged(visible);
    }

    private void toggleFullScreen() {
        Stage stage = stage();
        if (stage != null) {
            stage.setFullScreen(!stage.isFullScreen());
        }
    }

    private Stage stage() {
        Window window = window();
        return window instanceof Stage ? (Stage) window : null;
    }

    /**
     * Runs the existing update check on the app executor. The result is only
     * reported; nothing is ever downloaded or installed. No check runs at startup.
     */
    private void checkForUpdates() {
        try {
            state.getExecutor().submit(new CheckForUpdatesTask());
        } catch (RuntimeException error) {
            postNotification(NotificationSeverity.ERROR, "Update check unavailable",
                error.getMessage(), "Settings");
        }
    }

    private class CheckForUpdatesTask implements Runnable {
        public void run() {
            UpdateCheckResult result;
            try {
                result = state.getUpdates().check();
            } catch (RuntimeException error) {
                result = UpdateCheckResult.unavailable(
                    state.getUpdates().getCurrentVersion(),
                    "Update check failed: " + error.getMessage());
            }
            Platform.runLater(new CheckForUpdatesFinished(result));
        }
    }

    private class CheckForUpdatesFinished implements Runnable {
        private final UpdateCheckResult result;

        CheckForUpdatesFinished(UpdateCheckResult resultValue) {
            this.result = resultValue;
        }

        public void run() {
            NotificationSeverity severity = NotificationSeverity.INFO;
            String workspace = null;
            if (result.getStatus() == UpdateCheckResult.Status.AVAILABLE) {
                severity = NotificationSeverity.SUCCESS;
            } else if (result.getStatus() == UpdateCheckResult.Status.UNAVAILABLE) {
                severity = NotificationSeverity.WARNING;
                workspace = "Settings";
            } else if (result.getStatus() == UpdateCheckResult.Status.NOT_CONFIGURED) {
                workspace = "Settings";
            }
            postNotification(severity, UpdateNotice.title(result),
                UpdateNotice.detail(result), workspace);
        }
    }

    private int indexOf(String name) {
        for (int index = 0; index < NAMES.length; index++) {
            if (NAMES[index].equals(name)) {
                return index;
            }
        }
        return -1;
    }

    private Parent createViewSafely(String name) {
        try {
            return createView(name);
        } catch (RuntimeException error) {
            postNotification(NotificationSeverity.ERROR, "Could not open " + displayName(name),
                error.getMessage(), name);
            return new javafx.scene.control.Label("Could not open " + displayName(name));
        }
    }

    private void postNotification(NotificationSeverity severity, String title, String detail,
                                  String workspace) {
        notifications.post(severity, title, detail, workspace);
        refreshNotifications();
    }

    private void refreshNotifications() {
        if (Platform.isFxApplicationThread()) {
            if (notificationBell != null) {
                notificationBell.refresh();
            }
        } else {
            Platform.runLater(new NotificationRefresh());
        }
    }

    private void postRecoveryNotices() {
        List<String> notices = state.getRecoveryNotices();
        for (int index = 0; index < notices.size(); index++) {
            notifications.post(NotificationSeverity.WARNING,
                "Agent run needs attention", notices.get(index), "Agents");
        }
        if (notificationBell != null) {
            notificationBell.refresh();
        }
    }

    private Parent createView(String name) {
        if ("Chat".equals(name)) {
            chatView = new ChatView(state);
            return chatView.root();
        }
        if ("Usage".equals(name)) {
            usageView = new UsageView(state);
            return usageView.root();
        }
        return views.create(name);
    }

    private Window window() {
        Scene scene = root.getScene();
        return scene == null ? null : scene.getWindow();
    }

    private class CommandHandler implements EventHandler<ActionEvent> {
        private final String commandId;

        CommandHandler(String value) {
            this.commandId = value;
        }

        public void handle(ActionEvent event) {
            runCommand(commandId);
        }
    }

    private class NavigationVisibilityHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            applyNavigationVisibility();
        }
    }

    private class RouteHandler implements EventHandler<ActionEvent> {
        private final String route;

        RouteHandler(String routeValue) {
            this.route = routeValue;
        }

        public void handle(ActionEvent event) {
            show(this.route);
        }
    }

    private class AboutHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            dialogs.showInfo("About Tetherolide",
                "Tetherolide\nLocal-first agent workbench for chat, editing and research.");
        }
    }

    private class ShortcutsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String modifier = Shortcuts.displayName();
            dialogs.showInfo("Keyboard shortcuts",
                modifier + "+Enter  Send the current message\n"
                + "Escape  Cancel the current action\n"
                + modifier + "+K  Command palette\n"
                + modifier + "+1..0  Switch workspace\n"
                + modifier + "+N  New chat");
        }
    }

    private class ExportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Export data to folder");
            File chosen = chooser.showDialog(window());
            if (chosen == null) {
                return;
            }
            try {
                state.getExecutor().submit(new ExportTask(chosen.toPath()));
            } catch (RuntimeException error) {
                postNotification(NotificationSeverity.ERROR, "Export failed", error.getMessage(), "Data");
                dialogs.showError("Export failed", error.getMessage());
            }
        }
    }

    private class ImportHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose a backup folder");
            File chosen = chooser.showDialog(window());
            if (chosen == null) {
                return;
            }
            if (!dialogs.confirm("Import data", "Restore " + chosen.getName()
                    + " over the current data? Restart Tetherolide afterwards.")) {
                return;
            }
            try {
                state.getExecutor().submit(
                    new ImportTask(chosen.toPath(), state.getDataDirectory()));
            } catch (RuntimeException error) {
                postNotification(NotificationSeverity.ERROR, "Import failed", error.getMessage(), "Data");
                dialogs.showError("Import failed", error.getMessage());
            }
        }
    }

    private class ExportTask implements Runnable {
        private final Path destination;

        ExportTask(Path destinationValue) {
            this.destination = destinationValue;
        }

        public void run() {
            try {
                Path backup = state.getBackups().backup(this.destination);
                Platform.runLater(new ShowMessage("Export complete",
                    "Backup written to " + backup));
            } catch (RuntimeException error) {
                postNotification(NotificationSeverity.ERROR, "Export failed", error.getMessage(), "Data");
                Platform.runLater(new ShowError("Export failed", error.getMessage()));
            }
        }
    }

    private class ImportTask implements Runnable {
        private final Path source;
        private final Path target;

        ImportTask(Path sourceValue, Path targetValue) {
            this.source = sourceValue;
            this.target = targetValue;
        }

        public void run() {
            try {
                state.getBackups().verify(this.source);
                state.getBackups().restore(this.source, this.target);
                Platform.runLater(new ShowMessage("Import complete",
                    "Restart Tetherolide to use the restored data."));
            } catch (RuntimeException error) {
                postNotification(NotificationSeverity.ERROR, "Import failed", error.getMessage(), "Data");
                Platform.runLater(new ShowError("Import failed", error.getMessage()));
            }
        }
    }

    private class ShowMessage implements Runnable {
        private final String title;
        private final String message;

        ShowMessage(String titleValue, String messageValue) {
            this.title = titleValue;
            this.message = messageValue;
        }

        public void run() {
            dialogs.showInfo(this.title, this.message);
        }
    }

    private class ShowError implements Runnable {
        private final String title;
        private final String message;

        ShowError(String titleValue, String messageValue) {
            this.title = titleValue;
            this.message = messageValue;
        }

        public void run() {
            dialogs.showError(this.title, this.message);
        }
    }

    private class NotificationRefresh implements Runnable {
        public void run() {
            if (notificationBell != null) {
                notificationBell.refresh();
            }
        }
    }

    private class NavigationListener implements ChangeListener<Toggle> {
        public void changed(ObservableValue<? extends Toggle> source, Toggle oldValue,
                            Toggle newValue) {
            if (newValue != null && newValue.getUserData() instanceof String) {
                show((String) newValue.getUserData());
            }
            updateRovingTabStop();
        }
    }

    private class RovingNavigationHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() != KeyCode.LEFT && event.getCode() != KeyCode.RIGHT) {
                return;
            }
            int count = navigation.getChildren().size();
            if (count == 0) {
                return;
            }
            int current = -1;
            for (int index = 0; index < count; index++) {
                if (navigation.getChildren().get(index).isFocused()) {
                    current = index;
                    break;
                }
            }
            if (current < 0) {
                return;
            }
            int step = event.getCode() == KeyCode.RIGHT ? 1 : -1;
            int next = (current + step + count) % count;
            Node target = navigation.getChildren().get(next);
            if (target instanceof ToggleButton) {
                ((ToggleButton) target).setSelected(true);
            }
            target.requestFocus();
            event.consume();
        }
    }

    private class ResponsiveListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            if (headerBar == null) {
                return;
            }
            double width = newValue.doubleValue();
            boolean compact = width < 820;
            if (compact && !headerBar.getStyleClass().contains("compact")) {
                headerBar.getStyleClass().add("compact");
            } else if (!compact) {
                headerBar.getStyleClass().remove("compact");
            }
        }
    }

    private class SceneLifecycleListener implements ChangeListener<Scene> {
        public void changed(ObservableValue<? extends Scene> source, Scene oldScene,
                            Scene newScene) {
            if (newScene != null) {
                installPaletteShortcuts(newScene);
            }
            if (oldScene != null && newScene == null) {
                if (palette != null) {
                    palette.close();
                }
                for (int index = 0; index < focusDisposers.size(); index++) {
                    focusDisposers.get(index).dispose();
                }
                focusDisposers.clear();
                content.getChildren().clear();
                clearViews();
            }
        }
    }

    private void installPaletteShortcuts(Scene scene) {
        Runnable action = new OpenPaletteAction();
        scene.getAccelerators().put(KeyCombination.keyCombination("ctrl+k"), action);
        scene.getAccelerators().put(KeyCombination.keyCombination("meta+k"), action);
        // Ctrl/Cmd+N stays in TetherolideApp; these two are the chat-wide pair.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, new ChatShortcutFilter());
    }

    /**
     * Send and cancel work anywhere in Chat while respecting text fields: the
     * composer keeps its own handling, other text fields keep the send key but
     * Escape still cancels there.
     */
    private class ChatShortcutFilter implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            // The palette owns Escape and its own keys while it is open.
            if (palette != null && palette.isOpen()) {
                return;
            }
            if (chatView == null || !"Chat".equals(currentRoute)) {
                return;
            }
            if (event.getCode() == KeyCode.ENTER
                    && (event.isControlDown() || event.isMetaDown())) {
                if (chatView.handleSendShortcut()) {
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.ESCAPE) {
                if (chatView.handleCancelShortcut()) {
                    event.consume();
                }
            }
        }
    }

    private class OpenPaletteAction implements Runnable {
        public void run() {
            if (palette != null) {
                palette.open();
            }
        }
    }

    private class ShellPaletteActions implements PaletteActions {

        public List<PaletteEntry> staticEntries() {
            ArrayList<PaletteEntry> entries = new ArrayList<PaletteEntry>();
            for (int index = 0; index < NAMES.length; index++) {
                entries.add(new PaletteEntry(PaletteEntry.WORKSPACE,
                    displayName(NAMES[index]), "Workspace", NAMES[index]));
            }
            entries.add(new PaletteEntry(PaletteEntry.COMMAND, "New chat",
                "Command", "new-chat"));
            entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Toggle theme",
                "Command", "toggle-theme"));
            entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Refresh current view",
                "Command", "refresh-view"));
            entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Open settings",
                "Command", "open-settings"));
            entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Check for updates",
                "Command", "check-updates"));
            return entries;
        }

        public void activate(PaletteEntry entry) {
            if (entry == null) {
                return;
            }
            if (PaletteEntry.WORKSPACE.equals(entry.getKind())) {
                show(entry.getTarget());
            } else if (PaletteEntry.CONVERSATION.equals(entry.getKind())) {
                show("Chat");
            } else if (PaletteEntry.KNOWLEDGE.equals(entry.getKind())) {
                show("Library");
            } else if (PaletteEntry.COMMAND.equals(entry.getKind())) {
                runCommand(entry.getTarget());
            }
        }
    }
}
