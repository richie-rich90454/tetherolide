import com.tetherolide.app.AppState;
import com.tetherolide.knowledge.KnowledgeItem;
import com.tetherolide.ui.components.AppBrand;
import com.tetherolide.ui.components.AppIcons;
import com.tetherolide.ui.shell.MainShell;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Shape;
import javafx.scene.text.Font;
import javafx.css.PseudoClass;
import javafx.scene.control.TextField;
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
            verifyInteractiveThemeStates();
            capture();
        }

        private void verifyInteractiveThemeStates() {
            String originalTheme = state.getTheme();
            verifyTheme("dark");
            verifyTheme("light");
            state.setTheme(originalTheme);
        }

        private void verifyTheme(String theme) {
            boolean light = "light".equals(theme);
            ThemeSample sample = new ThemeSample();
            Scene scene = new Scene(sample.root, 900, 620);
            ThemeManager.setTheme(scene, state, theme);
            sample.root.applyCss();
            sample.root.layout();

            ThemeColors colors = new ThemeColors(light);
            assertCoreColors(sample, colors);
            assertIconStrokes(theme, sample, colors);
            System.out.println("THEME_STATES_VERIFIED " + theme
                + " modules, Library, actions, hover, focus, disabled, checkbox, dropdown, dialog");
        }

        private static void assertCoreColors(ThemeSample sample, ThemeColors colors) {
            assertColor("root background", colors.panel, background(sample.root));
            assertColor("selected module background", colors.selected,
                background(sample.selectedNav));
            assertColor("selected module text", colors.foreground,
                (Color) sample.selectedNav.getTextFill());
            assertColor("selected Library background", colors.library,
                background(sample.selectedLibrary));
            assertColor("selected Library text", colors.libraryForeground,
                (Color) sample.selectedLibrary.getTextFill());
            assertColor("primary action background", colors.action, background(sample.primary));
            assertContrast("primary action label", (Color) sample.primary.getTextFill(),
                colors.action);
            assertColor("hover control background", colors.hover, background(sample.hovered));
            assertColor("disabled control background", colors.disabled,
                background(sample.disabled));
            assertColor("focused field outline", colors.focus, borderColor(sample.focused));
            assertColor("disabled field background", colors.disabled,
                background(sample.disabledField));
            assertColor("selected checkbox background", colors.action,
                background((Region) sample.checked.lookup(".box")));
            assertColor("source dropdown arrow", colors.arrow,
                background((Region) sample.source.lookup(".arrow")));
            assertColor("dialog background", colors.panel, background(sample.dialog));
        }

        private static void assertIconStrokes(String theme, ThemeSample sample,
                ThemeColors colors) {
            Shape moduleIconStroke = (Shape) ((Group) sample.selectedNav.getGraphic())
                .lookup(".icon-stroke");
            if (moduleIconStroke == null) {
                throw new IllegalStateException(theme + " selected module icon has no stroke");
            }
            assertColor("selected module icon", colors.foreground,
                (Color) moduleIconStroke.getStroke());

            Group libraryIcon = (Group) sample.selectedLibrary.getGraphic();
            Shape iconStroke = (Shape) libraryIcon.lookup(".icon-stroke");
            if (iconStroke == null) {
                throw new IllegalStateException(theme + " selected Library icon has no stroke");
            }
            assertColor("selected Library icon", colors.libraryForeground,
                (Color) iconStroke.getStroke());
        }

    private static final class ThemeSample {

        final VBox root = new VBox(10);
        final Button selectedNav;
        final Button selectedLibrary;
        final Button primary;
        final Button hovered;
        final Button disabled;
        final TextField focused;
        final TextField disabledField;
        final CheckBox checked;
        final ComboBox<String> source;
        final DialogPane dialog;

        ThemeSample() {
            root.getStyleClass().addAll("root", "app-root");
            selectedNav = new Button("Library", AppIcons.create("library"));
            selectedNav.getStyleClass().addAll("nav-button", "nav-selected");
            selectedLibrary = new Button("Library", AppIcons.create("library"));
            selectedLibrary.getStyleClass().addAll("library-home", "active");
            primary = new Button("Add", AppIcons.create("plus"));
            primary.getStyleClass().add("primary-button");
            hovered = new Button("Hover state");
            hovered.getStyleClass().add("ghost-button");
            hovered.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            disabled = new Button("Disabled action");
            disabled.setDisable(true);
            focused = new TextField("Focused field");
            focused.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
            disabledField = new TextField("Disabled field");
            disabledField.setDisable(true);
            checked = new CheckBox("Selected option");
            checked.setSelected(true);
            source = new ComboBox<String>();
            source.getItems().add("notes");
            source.getSelectionModel().select(0);
            dialog = new DialogPane();
            dialog.setHeaderText("Confirmation");
            dialog.setContent(new Label("Dialog content remains readable."));
            root.getChildren().addAll(selectedNav, selectedLibrary, primary, hovered,
                disabled, focused, disabledField, checked, source, dialog);
        }
    }

    private static final class ThemeColors {

        final Color selected;
        final Color foreground;
        final Color library;
        final Color libraryForeground;
        final Color action;
        final Color hover;
        final Color focus;
        final Color panel;
        final Color disabled;
        final Color arrow;

        ThemeColors(boolean light) {
            selected = Color.web(light ? "#1a1a1a" : "#c2a066");
            foreground = Color.web(light ? "#ffffff" : "#080808");
            library = Color.web(light ? "#1a1a1a" : "#5c5c5c");
            libraryForeground = Color.web(light ? "#ffffff" : "#f5f5f5");
            action = Color.web(light ? "#1a1a1a" : "#c2a066");
            hover = Color.web(light ? "#ededed" : "#1c1c1c");
            focus = Color.web(light ? "#8c6a32" : "#c2a066");
            panel = Color.web(light ? "#ffffff" : "#000000");
            disabled = Color.web(light ? "#f5f5f5" : "#111111");
            arrow = Color.web(light ? "#686868" : "#a3a3a3");
        }
    }

        private static Color background(Region region) {
            if (region == null) {
                throw new IllegalStateException("Theme state node was not created");
            }
            Background value = region.getBackground();
            if (value != null) {
                for (BackgroundFill fill : value.getFills()) {
                    if (fill.getFill() instanceof Color) {
                        return (Color) fill.getFill();
                    }
                }
            }
            throw new IllegalStateException("Theme state has no resolved background");
        }

        private static Color borderColor(Region region) {
            if (region.getBorder() != null) {
                for (javafx.scene.layout.BorderStroke stroke : region.getBorder().getStrokes()) {
                    if (stroke.getTopStroke() instanceof Color) {
                        return (Color) stroke.getTopStroke();
                    }
                }
            }
            throw new IllegalStateException("Focused field has no resolved outline");
        }

        private static void assertColor(String name, Color expected, Color actual) {
            if (actual == null || !expected.equals(actual)) {
                throw new IllegalStateException(name + " expected " + expected
                    + " but resolved " + actual);
            }
        }

        private static void assertContrast(String name, Color foreground, Color background) {
            double first = luminance(foreground);
            double second = luminance(background);
            double ratio = (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
            if (ratio < 4.5) {
                throw new IllegalStateException(name + " contrast is only " + ratio + ":1");
            }
        }

        private static double luminance(Color color) {
            return 0.2126 * channel(color.getRed()) + 0.7152 * channel(color.getGreen())
                + 0.0722 * channel(color.getBlue());
        }

        private static double channel(double value) {
            return value <= 0.04045 ? value / 12.92
                : Math.pow((value + 0.055) / 1.055, 2.4);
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
