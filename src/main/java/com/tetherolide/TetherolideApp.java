package com.tetherolide;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import java.nio.file.Path;

/** JavaFX entry point. All slow initialization happens before the UI is shown. */
public class TetherolideApp extends Application {

    private AppState state;
    private MainShell shell;
    private Throwable startupError;

    public void init() {
        try {
            // init() runs off the JavaFX thread, so bounded OS detection is safe here.
            com.tetherolide.ui.theme.SystemTheme.warm();
            Path data = AppState.defaultDataDirectory();
            if (getParameters() != null && getParameters().getNamed().containsKey("data-dir")) {
                data = java.nio.file.Paths.get(getParameters().getNamed().get("data-dir"));
            }
            state = AppState.create(data);
        } catch (Throwable error) {
            startupError = error;
        }
    }

    public void start(Stage stage) {
        try (java.io.InputStream fontStream = getClass().getResourceAsStream(
                "/fonts/NotoSans-Variable.ttf")) {
            if (fontStream == null || Font.loadFont(fontStream, 13) == null) {
                throw new IllegalStateException("Bundled Noto Sans font could not be loaded");
            }
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Bundled Noto Sans font could not be loaded", error);
        }
        if (startupError != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            ThemeManager.install(alert);
            alert.setTitle("Tetherolide startup failed");
            alert.setHeaderText("Tetherolide could not initialize its local data store");
            alert.setContentText(String.valueOf(startupError.getMessage()));
            alert.showAndWait();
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
