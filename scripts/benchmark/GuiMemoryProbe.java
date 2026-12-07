import com.tetherolide.app.AppState;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Measurement-only GUI harness. It opens the real shell, visits every workspace
 * twice so the view cache is exercised, then holds still while the memory
 * script samples it. Run from scripts/benchmark with the application classpath.
 */
public final class GuiMemoryProbe extends Application {

    private static final String[] ROUTES = {
        "Chat", "Edit", "Agents", "Models", "Library", "Providers",
        "Integrations", "Usage", "Data", "Diagnostics", "Settings"
    };

    private AppState state;
    private MainShell shell;
    private int holdSeconds = 90;

    @Override
    public void init() throws Exception {
        String value = getParameters().getNamed().get("hold-seconds");
        if (value != null && value.length() > 0) {
            holdSeconds = Integer.parseInt(value);
        }
        Path data = Paths.get(getParameters().getNamed().get("data-dir"));
        state = AppState.create(data);
    }

    @Override
    public void start(Stage stage) {
        shell = new MainShell(state);
        Scene scene = new Scene(shell.root(), 1360, 820);
        ThemeManager.install(scene, state);
        stage.setTitle("Tetherolide memory probe");
        stage.setScene(scene);
        stage.show();
        Thread worker = new Thread(new VisitLoop());
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void stop() throws Exception {
        if (state != null) {
            state.close();
        }
    }

    private final class VisitLoop implements Runnable {

        public void run() {
            try {
                for (int round = 0; round < 2; round++) {
                    for (int index = 0; index < ROUTES.length; index++) {
                        Platform.runLater(new ShowTask(ROUTES[index]));
                        Thread.sleep(250L);
                    }
                }
                System.out.println("PROBE_VISITS_DONE");
                Thread.sleep(holdSeconds * 1000L);
                Platform.runLater(new ExitTask());
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private final class ShowTask implements Runnable {

        private final String route;

        ShowTask(String value) {
            this.route = value;
        }

        public void run() {
            if (shell != null) {
                shell.show(route);
            }
        }
    }

    private final class ExitTask implements Runnable {

        public void run() {
            Platform.exit();
        }
    }
}

/** Plain main class so the JavaFX launcher check does not reject the classpath run. */
final class ProbeMain {

    private ProbeMain() {
    }

    public static void main(String[] args) {
        Application.launch(GuiMemoryProbe.class, args);
    }
}
