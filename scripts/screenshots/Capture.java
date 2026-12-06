import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.ui.components.AppBrand;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.text.Font;
import javafx.util.Duration;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;

/** Offscreen capture of real JavaFX environments; no Stage is shown and no input is sent. */
public final class Capture {

    private Capture() {
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        String output = "docs/screenshots";
        if (args.length > 0) {
            output = args[0];
        }
        try (InputStream font = Capture.class.getResourceAsStream("/fonts/NotoSans-Variable.ttf")) {
            if (font == null || Font.loadFont(font, 13) == null) {
                throw new IOException("Bundled Noto Sans font could not be loaded");
            }
        } catch (IOException error) {
            System.err.println("CAPTURE FAILED: " + error.getMessage());
            return;
        }
        Platform.startup(new Startup(Paths.get(output)));
    }

    private static class Startup implements Runnable {
        private final Path output;

        Startup(Path value) {
            this.output = value;
        }

        public void run() {
            Path data = null;
            try {
                Files.createDirectories(output);
                data = Files.createTempDirectory("tetherolide-shots-");
                AppState state = AppState.create(data);
                seedLibrary(state);
                new Session(output, state, data).begin();
            } catch (Throwable error) {
                System.err.println("CAPTURE FAILED: " + error);
                error.printStackTrace(System.err);
                if (data != null) {
                    Session.deleteTree(data);
                }
                Platform.exit();
            }
        }
    }

    private static void seedLibrary(AppState state) {
        // Seed only the isolated capture database so snapshots exercise real table states.
        KnowledgeItem favorite = state.getKnowledge().add("Polar curves review", "notes", "",
            "Track symmetry, intercepts, and the sign of r while sketching each polar curve.",
            Arrays.asList("calculus", "ap"));
        state.getKnowledge().setFavorite(favorite.getId(), true);
        state.getKnowledge().add("Circular motion key ideas", "notes", "",
            "Relate tangential speed, angular speed, and centripetal acceleration to radius.",
            Arrays.asList("physics", "ap"));
        state.getKnowledge().add("AP Lang evidence strategies", "article", "",
            "Choose concise evidence, explain its relevance, and connect each example to the claim.",
            Arrays.asList("writing", "ap"));
    }

    private static class Session {
        private static final int SETTLE_MILLIS = 1400;

        private final Path output;
        private final AppState state;
        private final Path data;
        private final Shot[] shots;
        private int index;

        Session(Path outputDir, AppState stateValue, Path dataDir) {
            this.output = outputDir;
            this.state = stateValue;
            this.data = dataDir;
            this.shots = buildShots();
        }

        void begin() {
            capture();
        }

        private void capture() {
            if (index >= shots.length) {
                finish();
                return;
            }
            Shot shot = shots[index];
            if (shot.iconOnly) {
                write(AppBrand.icon(256), shot.file);
                index++;
                capture();
                return;
            }
            MainShell shell = new MainShell(state);
            shell.show(shot.environment);
            Scene scene = new Scene(shell.root(), shot.width, shot.height);
            ThemeManager.setTheme(scene, state, shot.light ? "light" : "dark");
            Timeline timeline = new Timeline(new KeyFrame(
                Duration.millis(SETTLE_MILLIS), new SettleAction(this, shot, scene)));
            timeline.play();
        }

        void write(Image image, String fileName) {
            try {
                File target = output.resolve(fileName).toFile();
                BufferedImage buffered = SwingFXUtils.fromFXImage(image, null);
                if (!ImageIO.write(buffered, "png", target)) {
                    throw new IOException("No PNG writer is available");
                }
                System.out.println("CAPTURED " + fileName + " "
                    + (int) image.getWidth() + "x" + (int) image.getHeight()
                    + " " + target.length() + " bytes");
            } catch (IOException error) {
                System.err.println("WRITE FAILED " + fileName + ": " + error);
            }
        }

        void advance() {
            index++;
            capture();
        }

        private void finish() {
            state.close();
            deleteTree(data);
            Platform.exit();
        }

        static void deleteTree(Path root) {
            try {
                Files.walkFileTree(root, new DeleteVisitor());
            } catch (IOException error) {
                System.err.println("Could not remove " + root + ": " + error);
            }
        }

        private static Shot[] buildShots() {
            Shot[] values = new Shot[27];
            int at = 0;
            values[at++] = new Shot("chat-dark-1440.png", "Chat", 1440, 900, false, false);
            values[at++] = new Shot("edit-dark-1440.png", "Edit", 1440, 900, false, false);
            values[at++] = new Shot("agents-dark-1440.png", "Agents", 1440, 900, false, false);
            values[at++] = new Shot("models-dark-1440.png", "Models", 1440, 900, false, false);
            values[at++] = new Shot("library-dark-1440.png", "Library", 1440, 900, false, false);
            values[at++] = new Shot("library-light-1440.png", "Library", 1440, 900, true, false);
            values[at++] = new Shot("providers-dark-1440.png", "Providers", 1440, 900, false, false);
            values[at++] = new Shot("integrations-dark-1440.png", "Integrations",
                1440, 900, false, false);
            values[at++] = new Shot("usage-dark-1440.png", "Usage", 1440, 900, false, false);
            values[at++] = new Shot("data-dark-1440.png", "Data", 1440, 900, false, false);
            values[at++] = new Shot("diagnostics-dark-1440.png", "Diagnostics",
                1440, 900, false, false);
            values[at++] = new Shot("agents-light-1440.png", "Agents", 1440, 900, true, false);
            values[at++] = new Shot("models-light-1440.png", "Models", 1440, 900, true, false);
            values[at++] = new Shot("usage-light-1440.png", "Usage", 1440, 900, true, false);
            values[at++] = new Shot("data-light-1440.png", "Data", 1440, 900, true, false);
            values[at++] = new Shot("diagnostics-light-1440.png", "Diagnostics",
                1440, 900, true, false);
            values[at++] = new Shot("settings-dark-1440.png", "Settings", 1440, 900, false, false);
            values[at++] = new Shot("chat-light-1440.png", "Chat", 1440, 900, true, false);
            values[at++] = new Shot("edit-light-1440.png", "Edit", 1440, 900, true, false);
            values[at++] = new Shot("providers-light-1440.png", "Providers", 1440, 900, true, false);
            values[at++] = new Shot("integrations-light-1440.png", "Integrations",
                1440, 900, true, false);
            values[at++] = new Shot("settings-light-1440.png", "Settings", 1440, 900, true, false);
            values[at++] = new Shot("library-narrow-700.png", "Library", 700, 620, false, false);
            values[at++] = new Shot("library-narrow-light-700.png", "Library",
                700, 620, true, false);
            values[at++] = new Shot("chat-narrow-700.png", "Chat", 700, 620, false, false);
            values[at++] = new Shot("chat-narrow-light-700.png", "Chat",
                700, 620, true, false);
            values[at] = new Shot("favicon-preview.png", "", 256, 256, false, true);
            return values;
        }

        private static class DeleteVisitor extends SimpleFileVisitor<Path> {
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                    throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            public FileVisitResult postVisitDirectory(Path directory, IOException error)
                    throws IOException {
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        }
    }

    private static class SettleAction implements EventHandler<ActionEvent> {
        private static final int MAX_DIAGNOSTICS_RETRIES = 150;

        private final Session session;
        private final Shot shot;
        private final Scene scene;
        private int diagnosticsRetries;

        SettleAction(Session value, Shot item, Scene valueScene) {
            this.session = value;
            this.shot = item;
            this.scene = valueScene;
        }

        public void handle(ActionEvent event) {
            if ("Diagnostics".equals(shot.environment)
                    && !hasCompletedDiagnosticsSample()
                    && diagnosticsRetries < MAX_DIAGNOSTICS_RETRIES) {
                diagnosticsRetries++;
                Timeline retry = new Timeline(new KeyFrame(Duration.millis(100), this));
                retry.play();
                return;
            }
            try {
                assertSettingsThemeMatchesCapture();
                WritableImage image = scene.snapshot(null);
                session.write(image, shot.file);
                session.advance();
            } catch (Throwable error) {
                System.err.println("SNAPSHOT FAILED " + shot.file + ": " + error);
                error.printStackTrace(System.err);
                Platform.exit();
            }
        }

        private void assertSettingsThemeMatchesCapture() {
            if (!"Settings".equals(shot.environment)) {
                return;
            }
            if (!ThemeManager.areThemeControlsSynchronized(session.state)) {
                throw new IllegalStateException("Settings theme control was not captured in "
                    + shot.file);
            }
        }

        private boolean hasCompletedDiagnosticsSample() {
            for (Node node : scene.getRoot().lookupAll(".status-line")) {
                if (node instanceof Label) {
                    String text = ((Label) node).getText();
                    if ("Sample updated.".equals(text) || text.startsWith("Sample failed:")
                            || text.startsWith("Sampler busy:")) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static class Shot {
        final String file;
        final String environment;
        final int width;
        final int height;
        final boolean light;
        final boolean iconOnly;

        Shot(String fileName, String environmentName, int wide, int high,
                boolean lightTheme, boolean icon) {
            this.file = fileName;
            this.environment = environmentName;
            this.width = wide;
            this.height = high;
            this.light = lightTheme;
            this.iconOnly = icon;
        }
    }
}
