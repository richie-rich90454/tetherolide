package com.tetherolide;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.shell.MainShell;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import java.nio.file.Path;

/** JavaFX entry point. All slow initialization happens before the UI is shown. */
public class TetherolideApp extends Application {

    private AppState state;
    private Throwable startupError;

    public void init() {
        try {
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
        if (startupError != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Tetherolide startup failed");
            alert.setHeaderText("Tetherolide could not initialize its local data store");
            alert.setContentText(String.valueOf(startupError.getMessage()));
            alert.showAndWait();
            return;
        }
        MainShell shell = new MainShell(state);
        Scene scene = new Scene(shell.root(), 1360, 820);
        scene.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());
        if ("light".equals(state.getTheme())) {
            scene.getStylesheets().add(getClass().getResource("/styles/light.css")
                .toExternalForm());
        }
        stage.setTitle("Tetherolide");
        stage.setMinWidth(640);
        stage.setMinHeight(460);
        stage.setScene(scene);
        stage.show();
    }

    public void stop() {
        if (state != null) {
            state.close();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
