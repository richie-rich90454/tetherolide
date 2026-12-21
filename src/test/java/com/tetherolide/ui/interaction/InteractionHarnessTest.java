package com.tetherolide.ui.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Bounded, headless JavaFX interaction harness: real controls are fired on the FX
 * thread and the observable state they produce is asserted. The toolkit starts once
 * for the class; every posted action is joined with a latch.
 */
public class InteractionHarnessTest {

    private static final long FX_TIMEOUT_SECONDS = 20L;
    private static final long TOOLKIT_TIMEOUT_SECONDS = 30L;
    private static final String FIXTURE_KEY = "sk-interaction-fixture";
    private static final String FIXTURE_MODEL = "fixture-chat-1";
    private static final String SECOND_MODEL = "rate-limit-model";

    private static final String[] WORKSPACES = {
        "Chat", "Edit", "Agents", "Models", "Library", "Providers",
        "Integrations", "Usage", "Data", "Diagnostics", "Settings"
    };
    private static final String[] PRIMARY_WORKSPACES = {
        "Chat", "Edit", "Library", "Providers", "Integrations", "Settings"
    };

    private static final List<Throwable> FX_ERRORS =
        Collections.synchronizedList(new ArrayList<Throwable>());
    private static boolean toolkitAvailable;
    private static String toolkitFailure = "";

    @TempDir
    Path tempDirectory;

    private AppState state;
    private MainShell shell;
    private Scene scene;

    // ---------------------------------------------------------------- toolkit

    @BeforeAll
    static void startToolkitOnce() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(new ToolkitStart(started));
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        } catch (Throwable error) {
            toolkitFailure = String.valueOf(error);
            started.countDown();
        }
        if (!started.await(TOOLKIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                && toolkitFailure.length() == 0) {
            toolkitFailure = "the toolkit did not start within "
                + TOOLKIT_TIMEOUT_SECONDS + " seconds";
        }
        assumeTrue(toolkitFailure.length() == 0,
            "JavaFX toolkit cannot start in this environment: " + toolkitFailure);
        toolkitAvailable = true;
        // The scheduler must know a toolkit is running for background UI updates to land.
        com.tetherolide.ui.ToolkitLifecycle.markRunning();
        runFx(new InstallErrorHandler());
    }

    private static final class ToolkitStart implements Runnable {
        private final CountDownLatch latch;

        ToolkitStart(CountDownLatch value) {
            this.latch = value;
        }

        public void run() {
            // Keep the platform alive between tests; no Stage is ever shown.
            Platform.setImplicitExit(false);
            Thread.currentThread().setUncaughtExceptionHandler(new FxErrorHandler());
            latch.countDown();
        }
    }

    private static final class InstallErrorHandler implements Runnable {
        public void run() {
            Thread.currentThread().setUncaughtExceptionHandler(new FxErrorHandler());
        }
    }

    private static final class FxErrorHandler implements Thread.UncaughtExceptionHandler {
        public void uncaughtException(Thread thread, Throwable error) {
            FX_ERRORS.add(error);
        }
    }

    // ---------------------------------------------------------------- lifecycle

    @AfterEach
    void settleAndCheckFxThread() throws Exception {
        if (!toolkitAvailable) {
            return;
        }
        settleFxQueue();
        if (state != null) {
            state.close();
            state = null;
        }
        settleFxQueue();
        List<Throwable> captured;
        synchronized (FX_ERRORS) {
            captured = new ArrayList<Throwable>(FX_ERRORS);
            FX_ERRORS.clear();
        }
        if (!captured.isEmpty()) {
            Throwable first = captured.get(0);
            throw new AssertionError(
                "Uncaught exception on the JavaFX thread: " + first, first);
        }
    }

    private void settleFxQueue() throws Exception {
        runFx(new NoOp());
        Thread.sleep(100L);
        runFx(new NoOp());
    }

    private static final class NoOp implements Runnable {
        public void run() {
        }
    }

    // ---------------------------------------------------------------- FX helpers

    private static void runFx(Runnable action) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final Throwable[] failure = new Throwable[1];
        Platform.runLater(new FxCall(action, latch, failure));
        assertTrue(latch.await(FX_TIMEOUT_SECONDS, TimeUnit.SECONDS),
            "An action posted to the FX thread did not finish in time");
        rethrow(failure[0]);
    }

    private static void rethrow(Throwable failure) throws Exception {
        if (failure == null) {
            return;
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure instanceof Exception) {
            throw (Exception) failure;
        }
        throw new IllegalStateException(failure);
    }

    private static final class FxCall implements Runnable {
        private final Runnable action;
        private final CountDownLatch latch;
        private final Throwable[] failure;

        FxCall(Runnable value, CountDownLatch latchValue, Throwable[] failureValue) {
            this.action = value;
            this.latch = latchValue;
            this.failure = failureValue;
        }

        public void run() {
            try {
                action.run();
            } catch (Throwable error) {
                failure[0] = error;
            } finally {
                latch.countDown();
            }
        }
    }

    private interface FxCondition {
        boolean holds();
    }

    private void awaitFx(String description, FxCondition condition) throws Exception {
        long deadline = System.currentTimeMillis() + FX_TIMEOUT_SECONDS * 1000L;
        while (System.currentTimeMillis() < deadline) {
            boolean[] result = new boolean[1];
            runFx(new CheckCondition(condition, result));
            if (result[0]) {
                return;
            }
            Thread.sleep(25L);
        }
        throw new AssertionError("Timed out waiting for " + description);
    }

    private static final class CheckCondition implements Runnable {
        private final FxCondition condition;
        private final boolean[] result;

        CheckCondition(FxCondition value, boolean[] resultValue) {
            this.condition = value;
            this.result = resultValue;
        }

        public void run() {
            result[0] = condition.holds();
        }
    }

    private interface NodeMatch {
        boolean matches(Node node);
    }

    private static Node find(Parent root, String selector, NodeMatch match) {
        for (Node node : root.lookupAll(selector)) {
            if (match.matches(node)) {
                return node;
            }
        }
        return null;
    }

    private static TextField findTextField(Parent root, String accessibleText) {
        Node node = find(root, ".text-field", new AccessibleTextField(accessibleText));
        return (TextField) node;
    }

    private static final class AccessibleTextField implements NodeMatch {
        private final String text;

        AccessibleTextField(String value) {
            this.text = value;
        }

        public boolean matches(Node node) {
            return node instanceof TextField
                && text.equals(((TextField) node).getAccessibleText());
        }
    }

    private static Button findButton(Parent root, String text) {
        Node node = find(root, ".button", new NamedButton(text));
        return (Button) node;
    }

    private static final class NamedButton implements NodeMatch {
        private final String text;

        NamedButton(String value) {
            this.text = value;
        }

        public boolean matches(Node node) {
            return node instanceof Button && text.equals(((Button) node).getText());
        }
    }

    private static boolean isPrimary(String workspace) {
        for (int index = 0; index < PRIMARY_WORKSPACES.length; index++) {
            if (PRIMARY_WORKSPACES[index].equals(workspace)) {
                return true;
            }
        }
        return false;
    }

    private void buildShell() throws Exception {
        state = AppState.create(tempDirectory.resolve("app-data"));
        runFx(new BuildShell());
    }

    private final class BuildShell implements Runnable {
        public void run() {
            shell = new MainShell(state);
            scene = new Scene(shell.root(), 1280, 800);
            ThemeManager.install(scene, state);
            shell.root().applyCss();
            shell.root().layout();
        }
    }

    // ---------------------------------------------------------------- tests

    @Test
    @Timeout(180)
    void everyWorkspaceNavigatesAndMarksItsSelection() throws Exception {
        buildShell();
        for (int index = 0; index < WORKSPACES.length; index++) {
            final String workspace = WORKSPACES[index];
            runFx(new Navigate(workspace));
        }
    }

    private final class Navigate implements Runnable {
        private final String workspace;

        Navigate(String value) {
            this.workspace = value;
        }

        public void run() {
            shell.show(workspace);
            shell.root().applyCss();
            shell.root().layout();
            Parent content = (Parent) shell.root().lookup(".content-surface");
            assertNotNull(content, workspace + " has no content surface");
            assertEquals(1, content.getChildrenUnmodifiable().size(),
                workspace + " did not replace the content surface");
            assertNotNull(content.getChildrenUnmodifiable().get(0),
                workspace + " rendered nothing");
            if (isPrimary(workspace)) {
                ToggleButton selected = null;
                for (Node node : shell.root().lookupAll(".nav-button")) {
                    if (node instanceof ToggleButton
                            && workspace.equals(node.getUserData())) {
                        selected = (ToggleButton) node;
                    }
                }
                assertNotNull(selected, workspace + " has no navigation button");
                assertTrue(selected.isSelected(),
                    workspace + " button is not selected after navigation");
            } else {
                Node more = shell.root().lookup(".nav-more");
                assertNotNull(more);
                assertTrue(more.getStyleClass().contains("nav-selected"),
                    workspace + " did not mark the More menu as selected");
            }
        }
    }

    @Test
    @Timeout(120)
    void themeCheckboxSwitchesSceneStylesheetBothWays() throws Exception {
        buildShell();
        runFx(new ShowWorkspace("Settings"));
        final String lightStylesheet =
            ThemeManager.class.getResource("/styles/light.css").toExternalForm();
        runFx(new ToggleTheme(lightStylesheet));
    }

    private final class ShowWorkspace implements Runnable {
        private final String workspace;

        ShowWorkspace(String value) {
            this.workspace = value;
        }

        public void run() {
            shell.show(workspace);
            shell.root().applyCss();
            shell.root().layout();
        }
    }

    private final class ToggleTheme implements Runnable {
        private final String lightStylesheet;

        ToggleTheme(String value) {
            this.lightStylesheet = value;
        }

        public void run() {
            shell.root().applyCss();
            shell.root().layout();
            CheckBox box = null;
            for (Node node : shell.root().lookupAll(".check-box")) {
                if (node instanceof CheckBox
                        && "Use light theme".equals(((CheckBox) node).getText())) {
                    box = (CheckBox) node;
                }
            }
            assertNotNull(box, "Settings has no light theme checkbox");
            assertFalse(box.isSelected(), "theme checkbox started selected");
            assertFalse(scene.getStylesheets().contains(lightStylesheet));

            box.fire();
            assertTrue(box.isSelected(), "theme checkbox did not select");
            assertEquals("light", state.getTheme(), "light theme was not persisted");
            assertTrue(scene.getStylesheets().contains(lightStylesheet),
                "light stylesheet was not applied to the scene");

            box.fire();
            assertFalse(box.isSelected(), "theme checkbox did not clear");
            assertEquals("dark", state.getTheme(), "dark theme was not persisted");
            assertFalse(scene.getStylesheets().contains(lightStylesheet),
                "light stylesheet was not removed from the scene");
        }
    }

    @Test
    @Timeout(120)
    void newCollectionDialogOpensAndIsCancelled() throws Exception {
        buildShell();
        final MenuItem[] collectionItem = new MenuItem[1];
        runFx(new FindNewCollectionItem(collectionItem));
        final int before = state.getConversations().listCollections(200, 0).size();
        final DialogOutcome outcome = new DialogOutcome();
        runFx(new OpenAndCancelDialog(collectionItem[0], outcome));
        assertTrue(outcome.seen, "the New collection dialog never appeared");
        assertTrue(outcome.cancelled, "the New collection dialog was not cancelled");
        assertEquals(before, state.getConversations().listCollections(200, 0).size(),
            "cancelling the dialog created a collection anyway");
    }

    private final class FindNewCollectionItem implements Runnable {
        private final MenuItem[] result;

        FindNewCollectionItem(MenuItem[] value) {
            this.result = value;
        }

        public void run() {
            MenuButton more = null;
            for (Node node : shell.root().lookupAll(".menu-button")) {
                if (node instanceof MenuButton
                        && "More".equals(((MenuButton) node).getText())) {
                    more = (MenuButton) node;
                }
            }
            assertNotNull(more, "the chat More menu is missing");
            for (int index = 0; index < more.getItems().size(); index++) {
                MenuItem item = more.getItems().get(index);
                if ("New collection".equals(item.getText())) {
                    result[0] = item;
                }
            }
            assertNotNull(result[0], "the New collection item is missing");
        }
    }

    private final class OpenAndCancelDialog implements Runnable {
        private final MenuItem item;
        private final DialogOutcome outcome;

        OpenAndCancelDialog(MenuItem value, DialogOutcome outcomeValue) {
            this.item = value;
            this.outcome = outcomeValue;
        }

        public void run() {
            Platform.runLater(new CancelDialog(outcome, 80));
            item.fire();
        }
    }

    private static final class DialogOutcome {
        private boolean seen;
        private boolean cancelled;
    }

    private static final class CancelDialog implements Runnable {
        private final DialogOutcome outcome;
        private final int attempts;

        CancelDialog(DialogOutcome value, int remaining) {
            this.outcome = value;
            this.attempts = remaining;
        }

        public void run() {
            if (attempts <= 0) {
                return;
            }
            for (Window window : Window.getWindows()) {
                if (window.getScene() == null
                        || !(window.getScene().getRoot() instanceof DialogPane)) {
                    continue;
                }
                DialogPane pane = (DialogPane) window.getScene().getRoot();
                outcome.seen = true;
                Node cancel = pane.lookupButton(ButtonType.CANCEL);
                if (cancel instanceof Button) {
                    ((Button) cancel).fire();
                    outcome.cancelled = true;
                    return;
                }
            }
            Platform.runLater(new CancelDialog(outcome, attempts - 1));
        }
    }

    @Test
    @Timeout(180)
    void chatComposerSendsThroughLocalFixtureProvider() throws Exception {
        FixtureOpenAiHandler fixture = new FixtureOpenAiHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/models", fixture);
            server.createContext("/v1/chat/completions", fixture);
            server.setExecutor(null);
            server.start();
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            com.tetherolide.domain.ProviderAccount account =
                stateForFixture(endpoint);
            int discovered = state.getProviders().discover(account.getId());
            assertTrue(discovered >= 2, "fixture discovery saved no models");

            runFx(new BuildShell());
            awaitFx("the fixture account and model to reach the composer",
                new ComposerReady());

            final TextArea[] composer = new TextArea[1];
            final Button[] send = new Button[1];
            final Button[] stop = new Button[1];
            final Label[] status = new Label[1];
            runFx(new LocateComposer(composer, send, stop, status));

            runFx(new ClickEmptySend(send[0], status[0]));
            assertEquals(0, fixture.completions,
                "an empty send still reached the provider");

            runFx(new TypeAndSend(composer[0], send[0], stop[0]));

            awaitFx("the streamed answer to finish", new StreamFinished(send[0], stop[0]));
            assertEquals(1, fixture.completions, "the provider was not called once");
            assertEquals("Bearer " + FIXTURE_KEY, fixture.authorization,
                "the provider did not receive the fixture credential");

            List<com.tetherolide.domain.ChatMessage> messages = awaitPersistedExchange();
            assertEquals(2, messages.size(), "the exchange was not persisted");
            assertEquals("user", messages.get(0).getRole());
            assertEquals("assistant", messages.get(1).getRole());
            assertTrue(messages.get(1).getText().contains("harborlight"),
                "the fixture answer was not stored");
        } finally {
            server.stop(0);
        }
    }

    /** The assistant answer is persisted on a background task after the stream settles. */
    private List<com.tetherolide.domain.ChatMessage> awaitPersistedExchange()
            throws Exception {
        long deadline = System.currentTimeMillis() + FX_TIMEOUT_SECONDS * 1000L;
        List<com.tetherolide.domain.ChatMessage> messages = new ArrayList<com.tetherolide.domain.ChatMessage>();
        while (System.currentTimeMillis() < deadline) {
            List<com.tetherolide.domain.Conversation> conversations =
                state.getConversations().list(10, 0);
            if (!conversations.isEmpty()) {
                messages = state.getConversations().messages(
                    conversations.get(0).getId(), 10, 0L);
                if (messages.size() >= 2) {
                    return messages;
                }
            }
            Thread.sleep(25L);
        }
        return messages;
    }

    /** Creates the state for the fixture test; kept separate so the server owns the try block. */
    private com.tetherolide.domain.ProviderAccount stateForFixture(String endpoint)
            throws Exception {
        state = AppState.create(tempDirectory.resolve("app-data"));
        return state.getProviders().addAccount(
            "openai", "Interaction fixture", endpoint, FIXTURE_KEY);
    }

    private final class ComposerReady implements FxCondition {
        public boolean holds() {
            for (Node node : shell.root().lookupAll(".combo-box")) {
                if (!(node instanceof ComboBox)) {
                    continue;
                }
                ComboBox<?> box = (ComboBox<?>) node;
                if (box.getItems().contains(FIXTURE_MODEL)
                        && FIXTURE_MODEL.equals(box.getSelectionModel().getSelectedItem())) {
                    return true;
                }
            }
            return false;
        }
    }

    private final class LocateComposer implements Runnable {
        private final TextArea[] composer;
        private final Button[] send;
        private final Button[] stop;
        private final Label[] status;

        LocateComposer(TextArea[] composerValue, Button[] sendValue,
                Button[] stopValue, Label[] statusValue) {
            this.composer = composerValue;
            this.send = sendValue;
            this.stop = stopValue;
            this.status = statusValue;
        }

        public void run() {
            for (Node node : shell.root().lookupAll(".composer-input")) {
                if (node instanceof TextArea) {
                    composer[0] = (TextArea) node;
                }
            }
            for (Node node : shell.root().lookupAll(".send-button")) {
                if (node instanceof Button) {
                    send[0] = (Button) node;
                }
            }
            for (Node node : shell.root().lookupAll(".stop-button")) {
                if (node instanceof Button) {
                    stop[0] = (Button) node;
                }
            }
            for (Node node : shell.root().lookupAll(".composer-status")) {
                if (node instanceof Label) {
                    status[0] = (Label) node;
                }
            }
            assertNotNull(composer[0], "the chat composer is missing");
            assertNotNull(send[0], "the Send button is missing");
            assertNotNull(stop[0], "the Stop button is missing");
            assertNotNull(status[0], "the composer status line is missing");
            assertFalse(stop[0].isVisible(), "Stop started visible");
        }
    }

    private final class ClickEmptySend implements Runnable {
        private final Button send;
        private final Label status;

        ClickEmptySend(Button sendValue, Label statusValue) {
            this.send = sendValue;
            this.status = statusValue;
        }

        public void run() {
            send.fire();
            assertEquals("Type a message to send.", status.getText(),
                "an empty send did not report its guard");
            assertFalse(send.isDisabled(), "Send was disabled after a rejected empty send");
        }
    }

    private final class TypeAndSend implements Runnable {
        private final TextArea composer;
        private final Button send;
        private final Button stop;

        TypeAndSend(TextArea composerValue, Button sendValue, Button stopValue) {
            this.composer = composerValue;
            this.send = sendValue;
            this.stop = stopValue;
        }

        public void run() {
            composer.setText("Hello from the interaction harness");
            send.fire();
            assertEquals("", composer.getText(), "Send did not clear the composer");
            assertTrue(send.isDisabled(), "Send stayed enabled while streaming");
            assertTrue(stop.isVisible(), "Stop stayed hidden while streaming");
            assertTrue(stop.isManaged(), "Stop stayed unmanaged while streaming");
        }
    }

    private final class StreamFinished implements FxCondition {
        private final Button send;
        private final Button stop;

        StreamFinished(Button sendValue, Button stopValue) {
            this.send = sendValue;
            this.stop = stopValue;
        }

        public boolean holds() {
            return !send.isDisabled() && !stop.isVisible();
        }
    }

    @Test
    @Timeout(180)
    void modelFilterNarrowsTheLoadedCatalog() throws Exception {
        FixtureOpenAiHandler fixture = new FixtureOpenAiHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/models", fixture);
            server.createContext("/v1/chat/completions", fixture);
            server.setExecutor(null);
            server.start();
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            com.tetherolide.domain.ProviderAccount account = stateForFixture(endpoint);
            state.getProviders().discover(account.getId());

            runFx(new BuildShell());
            runFx(new ShowWorkspace("Models"));
            awaitFx("the model catalog to load", new CatalogLoaded(2));

            applyFilter(SECOND_MODEL, SECOND_MODEL);
            applyFilter(FIXTURE_MODEL, FIXTURE_MODEL);
            applyFilter("", "");
        } finally {
            server.stop(0);
        }
    }

    private final class CatalogLoaded implements FxCondition {
        private final int expected;

        CatalogLoaded(int value) {
            this.expected = value;
        }

        public boolean holds() {
            java.util.List<?> items = firstItems();
            return items != null && items.size() == expected;
        }
    }

    /** The catalog may be a ListView or, after the redesign, a TableView. */
    private java.util.List<?> firstItems() {
        javafx.scene.control.TableView<?> catalog = catalogTable(shell.root());
        if (catalog != null) {
            return catalog.getItems();
        }
        Node node = shell.root().lookup(".list-view");
        if (node instanceof ListView) {
            return ((ListView<?>) node).getItems();
        }
        return null; // why: the catalog control is not in the scene yet
    }

    private static javafx.scene.control.TableView<?> catalogTable(Node node) {
        if (node instanceof javafx.scene.control.TableView
                && "Model catalog".equals(node.getAccessibleText())) {
            return (javafx.scene.control.TableView<?>) node;
        }
        if (node instanceof javafx.scene.Parent) {
            for (Node child : ((javafx.scene.Parent) node).getChildrenUnmodifiable()) {
                javafx.scene.control.TableView<?> found = catalogTable(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null; // why: this subtree holds no catalog table
    }

    /** The filter is debounced, so the text is set first and the catalog awaited after. */
    private void applyFilter(String filterText, String expectedId) throws Exception {
        runFx(new SetFilterText(filterText));
        awaitFx("the catalog to filter by \"" + filterText + "\"",
            new CatalogFiltered(expectedId));
    }

    private final class SetFilterText implements Runnable {
        private final String filterText;

        SetFilterText(String value) {
            this.filterText = value;
        }

        public void run() {
            shell.root().applyCss();
            shell.root().layout();
            TextField filter = findTextField(shell.root(),
                "Filter the loaded model catalog by identifier");
            assertNotNull(filter, "the model filter field is missing");
            filter.setText(this.filterText);
        }
    }

    private final class CatalogFiltered implements FxCondition {
        private final String expectedId;

        CatalogFiltered(String value) {
            this.expectedId = value;
        }

        public boolean holds() {
            java.util.List<?> items = firstItems();
            if (items == null) {
                return false;
            }
            if (expectedId.length() == 0) {
                return items.size() == 2;
            }
            if (items.size() != 1) {
                return false;
            }
            Object first = items.get(0);
            return first instanceof ModelDescriptor
                && expectedId.equals(((ModelDescriptor) first).getId());
        }
    }

    @Test
    @Timeout(120)
    void agentsRefreshDisablesItsButtonThenRestoresIt() throws Exception {
        buildShell();
        runFx(new ShowWorkspace("Agents"));
        final Button[] refresh = new Button[1];
        final Label[] status = new Label[1];
        runFx(new LocateAgentsStatus(refresh, status));

        awaitFx("the initial agent refresh to finish",
            new AgentsRefreshIdle(refresh[0]));
        final String idleStatus = status[0].getText();

        runFx(new FireRefresh(refresh[0], status[0]));
        awaitFx("the clicked refresh to finish",
            new AgentsRefreshIdle(refresh[0]));
        assertEquals(idleStatus, status[0].getText(),
            "the refreshed status differs from the initial one");
    }

    private final class LocateAgentsStatus implements Runnable {
        private final Button[] refresh;
        private final Label[] status;

        LocateAgentsStatus(Button[] refreshValue, Label[] statusValue) {
            this.refresh = refreshValue;
            this.status = statusValue;
        }

        public void run() {
            shell.root().applyCss();
            shell.root().layout();
            refresh[0] = findButton(shell.root(), "Refresh");
            assertNotNull(refresh[0], "the Agents Refresh button is missing");
            for (Node node : shell.root().lookupAll(".status-line")) {
                if (node instanceof Label) {
                    status[0] = (Label) node;
                }
            }
            assertNotNull(status[0], "the Agents status label is missing");
        }
    }

    private final class AgentsRefreshIdle implements FxCondition {
        private final Button refresh;

        AgentsRefreshIdle(Button value) {
            this.refresh = value;
        }

        public boolean holds() {
            return !refresh.isDisabled();
        }
    }

    private final class FireRefresh implements Runnable {
        private final Button refresh;
        private final Label status;

        FireRefresh(Button refreshValue, Label statusValue) {
            this.refresh = refreshValue;
            this.status = statusValue;
        }

        public void run() {
            refresh.fire();
            assertTrue(refresh.isDisabled(),
                "Refresh did not disable itself while loading");
            assertEquals("Loading runs in the background...", status.getText(),
                "Refresh did not report that it started");
        }
    }

    // ---------------------------------------------------------------- fixture

    /** Local OpenAI-compatible endpoint: discovery, one streamed answer, no network. */
    private static final class FixtureOpenAiHandler implements HttpHandler {

        private static final String MODELS_JSON =
            "{\"object\":\"list\",\"data\":["
            + "{\"id\":\"fixture-chat-1\",\"object\":\"model\","
            + "\"display_name\":\"Fixture chat\",\"context_window\":128000,"
            + "\"capabilities\":{\"tools\":false,\"vision\":false}},"
            + "{\"id\":\"rate-limit-model\",\"object\":\"model\","
            + "\"display_name\":\"Rate limit model\",\"context_window\":4096}"
            + "]}";

        private static final String STREAM_JSON =
            "data: {\"id\":\"chatcmpl-interaction\",\"object\":\"chat.completion.chunk\","
            + "\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\","
            + "\"content\":\"The \"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"chatcmpl-interaction\",\"object\":\"chat.completion.chunk\","
            + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"harborlight\"},"
            + "\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"chatcmpl-interaction\",\"object\":\"chat.completion.chunk\","
            + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\" rises.\"},"
            + "\"finish_reason\":\"stop\"}]}\n\n"
            + "data: {\"id\":\"chatcmpl-interaction\",\"object\":\"chat.completion.chunk\","
            + "\"choices\":[],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":3}}\n\n"
            + "data: [DONE]\n\n";

        private volatile String authorization = "";
        private volatile int completions;

        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/models")) {
                respond(exchange, 200, MODELS_JSON, "application/json");
                return;
            }
            List<String> headers = exchange.getRequestHeaders().get("Authorization");
            authorization = headers == null || headers.isEmpty() ? "" : headers.get(0);
            completions++;
            respond(exchange, 200, STREAM_JSON, "text/event-stream");
        }

        private static void respond(HttpExchange exchange, int status,
                String payload, String type) throws IOException {
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(status, bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(bytes);
            } finally {
                output.close();
            }
            exchange.close();
        }
    }
}
