package com.tetherolide;

import com.tetherolide.app.AppState;
import com.tetherolide.security.DatabaseKeyProvider;
import com.tetherolide.storage.DatabaseKey;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.util.Callback;
import java.nio.file.Path;
import java.util.Optional;

/** JavaFX entry point. All slow initialization happens before the UI is shown. */
public class TetherolideApp extends Application {

    private AppState state;
    private MainShell shell;
    private Throwable startupError;
    private DatabaseKeyProvider keyProvider;
    private Path dataDirectory;
    private boolean passphraseRequired;

    public void init() {
        try {
            // init() runs off the JavaFX thread, so bounded OS detection is safe here.
            com.tetherolide.ui.theme.SystemTheme.warm();
            dataDirectory = AppState.defaultDataDirectory();
            if (getParameters() != null && getParameters().getNamed().containsKey("data-dir")) {
                dataDirectory = java.nio.file.Paths.get(getParameters().getNamed().get("data-dir"));
            }
            keyProvider = DatabaseKeyProvider.forLocalVault(dataDirectory);
            DatabaseKey key = keyProvider.resolve();
            if (key == null) {
                // The marker needs a passphrase; start() asks for it on the FX thread.
                passphraseRequired = true;
            } else {
                state = AppState.create(dataDirectory, key);
            }
        } catch (Throwable error) {
            startupError = error;
        }
    }

    public void start(Stage stage) {
        com.tetherolide.ui.ToolkitLifecycle.markRunning();
        try (java.io.InputStream fontStream = getClass().getResourceAsStream(
                "/fonts/NotoSans-Variable.ttf")) {
            if (fontStream == null || Font.loadFont(fontStream, 13) == null) {
                throw new IllegalStateException("Bundled Noto Sans font could not be loaded");
            }
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Bundled Noto Sans font could not be loaded", error);
        }
        if (startupError != null) {
            showStartupError(startupError);
            return;
        }
        if (passphraseRequired && !unlockWithPassphrase(stage)) {
            return;
        }
        MainShell shell = new MainShell(state);
        this.shell = shell;
        Scene scene = new Scene(shell.root(), 1360, 820);
        installAccelerators(scene);
        ThemeManager.install(scene, state);
        stage.setTitle("Tetherolide");
        stage.getIcons().add(com.tetherolide.ui.components.AppBrand.icon(64));
        stage.getIcons().add(com.tetherolide.ui.components.AppBrand.icon(32));
        stage.setMinWidth(640);
        stage.setMinHeight(460);
        stage.setScene(scene);
        stage.show();
    }

    /** Returns false when the dialog was cancelled or the passphrase failed. */
    private boolean unlockWithPassphrase(Stage stage) {
        String passphrase = askPassphrase(stage);
        if (passphrase == null) {
            return false;
        }
        char[] characters = passphrase.toCharArray();
        try {
            DatabaseKey key = keyProvider.keyFromPassphrase(characters);
            state = AppState.create(dataDirectory, key);
            return true;
        } catch (Throwable error) {
            showStartupError(error);
            return false;
        } finally {
            java.util.Arrays.fill(characters, '\0');
        }
    }

    /** Theme known before AppState exists: follow the operating system. */
    private String startupTheme() {
        return com.tetherolide.ui.theme.SystemTheme.isLight() ? "light" : "dark";
    }

    private String askPassphrase(Stage owner) {
        Dialog<String> dialog = new Dialog<String>();
        ThemeManager.install(dialog, startupTheme());
        // why: a modal dialog cannot be owned by a stage that has not been shown yet.
        if (owner != null && owner.isShowing()) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("Unlock Tetherolide");
        dialog.setHeaderText("The local database is encrypted");
        PasswordField field = new PasswordField();
        field.setPromptText("Database passphrase");
        field.setAccessibleText("Database passphrase");
        Label prompt = new Label(
            "Enter the passphrase for this data directory. It is not saved.");
        prompt.setLabelFor(field);
        VBox content = new VBox(8, prompt, field);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(new PassphraseResult(field));
        field.requestFocus();
        Optional<String> answer = dialog.showAndWait();
        return answer.isPresent() ? answer.get() : null;
    }

    /** Named converter because the project style forbids lambdas and method references. */
    private static final class PassphraseResult implements Callback<ButtonType, String> {

        private final PasswordField field;

        PassphraseResult(PasswordField fieldValue) {
            this.field = fieldValue;
        }

        public String call(ButtonType button) {
            return button == ButtonType.OK ? this.field.getText() : null;
        }
    }

    private void showStartupError(Throwable error) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        ThemeManager.install(alert, startupTheme());
        alert.setTitle("Tetherolide startup failed");
        alert.setHeaderText("Tetherolide could not initialize its local data store");
        alert.setContentText(String.valueOf(error.getMessage()));
        alert.showAndWait();
    }

    private void installAccelerators(Scene scene) {
        String[] environments = {"Chat", "Edit", "Agents", "Models", "Library", "Providers",
            "Integrations", "Usage", "Data", "Diagnostics", "Settings"};
        for (int index = 0; index < 10; index++) {
            String key = index == 9 ? "0" : Integer.toString(index + 1);
            scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("ctrl+" + key),
                new EnvironmentShortcut(environments[index]));
            scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("meta+" + key),
                new EnvironmentShortcut(environments[index]));
        }
        scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("ctrl+n"),
            new NewChatShortcut());
        scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("meta+n"),
            new NewChatShortcut());
    }

    private class EnvironmentShortcut implements Runnable {
        private final String environment;
        EnvironmentShortcut(String value) {
            this.environment = value;
        }
        public void run() {
            if (shell != null) {
                shell.show(environment);
            }
        }
    }

    private class NewChatShortcut implements Runnable {
        public void run() {
            if (shell != null) {
                shell.newChat();
            }
        }
    }

    public void stop() {
        if (state != null) {
            state.close();
        }
    }

    public static void main(String[] args) {
        // The packaged launcher selects the low-memory software pipeline; a user can
        // override it before the toolkit starts.
        String render = System.getenv("TETHEROLIDE_RENDER");
        if (render != null && supportedRender(render)) {
            System.setProperty("prism.order", render);
        }
        launch(args);
    }

    private static boolean supportedRender(String value) {
        String[] supported = {"sw", "d3d", "es2", "metal", "vk"};
        for (int index = 0; index < supported.length; index++) {
            if (supported[index].equals(value)) {
                return true;
            }
        }
        return false;
    }
}
