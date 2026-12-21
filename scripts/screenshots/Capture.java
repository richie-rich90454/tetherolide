import com.tetherolide.app.AppState;
import com.tetherolide.domain.Conversation;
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
import javafx.scene.control.ToggleButton;
import javafx.util.Duration;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Offscreen capture of real JavaFX environments; no Stage is shown and no input
 * is sent. Usage: Capture [outputDirectory] [fast|full].
 */
public final class Capture {

    private Capture() {
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        String output = "docs/screenshots";
        String mode = "fast";
        if (args.length > 0) {
            output = args[0];
        }
        if (args.length > 1) {
            mode = args[1].toLowerCase(Locale.ROOT);
        }
        if (!"fast".equals(mode) && !"full".equals(mode)) {
            System.err.println("CAPTURE FAILED: unknown capture set \"" + mode
                + "\"; use fast or full.");
            return;
        }
        try (InputStream font = Capture.class.getResourceAsStream("/fonts/NotoSans-Variable.ttf")) {
            if (font == null || Font.loadFont(font, 13) == null) {
                throw new IOException("Bundled Noto Sans font could not be loaded");
            }
        } catch (IOException error) {
            System.err.println("CAPTURE FAILED: " + error.getMessage());
            return;
        }
        Platform.startup(new Startup(Paths.get(output), mode));
    }

    private static class Startup implements Runnable {
        private final Path output;
        private final String mode;

        Startup(Path value, String captureMode) {
            this.output = value;
            this.mode = captureMode;
        }

        public void run() {
            Path data = null;
            AppState state = null;
            try {
                Files.createDirectories(output);
                data = Files.createTempDirectory("tetherolide-shots-");
                state = AppState.create(data);
                seedPopulatedFixture(state);
                new Session(output, state, data, mode).begin();
            } catch (Throwable error) {
                System.err.println("CAPTURE FAILED: " + error);
                error.printStackTrace(System.err);
                if (state != null) {
                    state.close();
                }
                if (data != null) {
                    Session.deleteTree(data);
                }
                Platform.exit();
            }
        }
    }

    /** Seeds only the isolated capture database so snapshots exercise real table states. */
    private static void seedPopulatedFixture(AppState state) {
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

        Conversation review = state.getConversations().create("Layout review", "chat");
        state.getConversations().append(review.getId(), "user",
            "How should the workspace grid adapt at 2560 pixels wide?");
        state.getConversations().append(review.getId(), "assistant",
            "Cap the reading column and give the extra width to the side rails.");
        Conversation audit = state.getConversations().create("Token audit", "chat");
        state.getConversations().append(audit.getId(), "user",
            "Which semantic tokens paint the workspace canvas?");
    }

    private static class Session {
        private static final int SETTLE_MILLIS = 1400;
        private static final long MAX_CAPTURE_MILLIS = 15L * 60L * 1000L;
        private static final int MAX_SHOTS = 128;

        private final Path output;
        private final AppState state;
        private final Path data;
        private final Shot[] shots;
        private final long startedAt;
        private int index;
        private AppState emptyState;
        private Path emptyData;
        private boolean closed;

        Session(Path outputDir, AppState stateValue, Path dataDir, String mode) {
            this.output = outputDir;
            this.state = stateValue;
            this.data = dataDir;
            this.shots = buildShots(mode);
            this.startedAt = System.currentTimeMillis();
        }

        void begin() {
            System.out.println("CAPTURE_MODE " + shots.length + " shots");
            for (int at = 0; at < shots.length; at++) {
                System.out.println("SHOT " + shots[at].file + " "
                    + shots[at].width + "x" + shots[at].height);
            }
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

            ThemeColors colors = ThemeColors.fromStylesheets(light);
            assertCoreColors(sample, colors);
            assertIconStrokes(theme, sample, colors);
            System.out.println("THEME_STATES_VERIFIED " + theme
                + " modules, Library, actions, hover, focus, disabled, checkbox, dropdown, dialog");
        }

        private static void assertCoreColors(ThemeSample sample, ThemeColors colors) {
            assertColor("root background", colors.canvas, background(sample.root));
            assertColor("selected module underline", colors.accent,
                bottomBorderColor(sample.selectedNav));
            assertColor("selected module text", colors.text,
                (Color) sample.selectedNav.getTextFill());
            assertColor("selected Library background", colors.library,
                background(sample.selectedLibrary));
            assertColor("selected Library text", colors.libraryForeground,
                (Color) sample.selectedLibrary.getTextFill());
            assertColor("primary action background", colors.action, background(sample.primary));
            assertContrast("primary action label", (Color) sample.primary.getTextFill(),
                colors.action);
            assertColor("hovered ghost control background", colors.elevated,
                background(sample.hovered));
            assertColor("disabled control background", colors.disabled,
                background(sample.disabled));
            assertColor("focused field outline", colors.focus, borderColor(sample.focused));
            assertColor("disabled field background", colors.disabled,
                background(sample.disabledField));
            assertColor("selected checkbox background", colors.action,
                background((Region) sample.checked.lookup(".box")));
            assertColor("source dropdown arrow", colors.arrow,
                background((Region) sample.source.lookup(".arrow")));
            assertColor("dialog background", colors.dialog, background(sample.dialog));
        }

        private static void assertIconStrokes(String theme, ThemeSample sample,
                ThemeColors colors) {
            Shape moduleIconStroke = (Shape) ((Group) sample.selectedNav.getGraphic())
                .lookup(".icon-stroke");
            if (moduleIconStroke == null) {
                throw new IllegalStateException(theme + " selected module icon has no stroke");
            }
            assertColor("selected module icon", colors.accent,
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
            final ToggleButton selectedNav;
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
                selectedNav = new ToggleButton("Library", AppIcons.create("library"));
                selectedNav.getStyleClass().add("nav-button");
                selectedNav.setSelected(true);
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

        /**
         * Expected colors are read from the same stylesheets JavaFX renders, so a
         * design-token change can never leave a stale assertion behind.
         */
        private static final class ThemeColors {

            final Color canvas;
            final Color selected;
            final Color accent;
            final Color text;
            final Color foreground;
            final Color library;
            final Color libraryForeground;
            final Color action;
            final Color elevated;
            final Color focus;
            final Color disabled;
            final Color arrow;
            final Color dialog;

            private ThemeColors(Map<String, Color> tokens) {
                canvas = token(tokens, "-t-canvas");
                selected = token(tokens, "-t-nav-selected");
                accent = token(tokens, "-t-accent");
                text = token(tokens, "-t-text");
                foreground = token(tokens, "-t-strong-foreground");
                library = token(tokens, "-t-library-selected");
                libraryForeground = token(tokens, "-t-library-selected-foreground");
                action = token(tokens, "-t-action");
                elevated = token(tokens, "-t-elevated");
                focus = token(tokens, "-t-focus");
                disabled = token(tokens, "-t-surface");
                arrow = token(tokens, "-t-muted");
                dialog = token(tokens, "-t-dialog");
            }

            static ThemeColors fromStylesheets(boolean light) {
                HashMap<String, Color> tokens = new HashMap<String, Color>();
                parseTokens("/styles/app.css", tokens);
                if (light) {
                    parseTokens("/styles/light.css", tokens);
                }
                return new ThemeColors(tokens);
            }

            private static void parseTokens(String resource, Map<String, Color> into) {
                String text = readResource(resource);
                Pattern pattern =
                    Pattern.compile("(-t-[a-z0-9-]+)\\s*:\\s*(#[0-9a-fA-F]{3,8})\\s*;");
                Matcher matcher = pattern.matcher(text);
                while (matcher.find()) {
                    into.put(matcher.group(1), Color.web(matcher.group(2)));
                }
            }

            private static String readResource(String name) {
                InputStream input = Capture.class.getResourceAsStream(name);
                if (input == null) {
                    throw new IllegalStateException("Missing stylesheet " + name);
                }
                try {
                    try {
                        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    } finally {
                        input.close();
                    }
                } catch (IOException error) {
                    throw new IllegalStateException("Could not read " + name, error);
                }
            }

            private static Color token(Map<String, Color> tokens, String name) {
                Color value = tokens.get(name);
                if (value == null) {
                    throw new IllegalStateException("Missing design token " + name);
                }
                return value;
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

        private static Color bottomBorderColor(Region region) {
            if (region.getBorder() != null) {
                for (javafx.scene.layout.BorderStroke stroke : region.getBorder().getStrokes()) {
                    if (stroke.getBottomStroke() instanceof Color) {
                        return (Color) stroke.getBottomStroke();
                    }
                }
            }
            throw new IllegalStateException("Selected navigation has no resolved underline");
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
            if (System.currentTimeMillis() - startedAt > MAX_CAPTURE_MILLIS) {
                fail(new IllegalStateException("Capture exceeded its time budget"));
                return;
            }
            Shot shot = shots[index];
            if (shot.iconOnly) {
                write(AppBrand.icon(256), shot.file);
                index++;
                capture();
                return;
            }
            try {
                AppState shotState = stateFor(shot);
                MainShell shell = new MainShell(shotState);
                shell.show(shot.environment);
                Scene scene = new Scene(shell.root(), shot.width, shot.height);
                ThemeManager.setTheme(scene, shotState, shot.light ? "light" : "dark");
                Timeline timeline = new Timeline(new KeyFrame(
                    Duration.millis(SETTLE_MILLIS),
                    new SettleAction(this, shot, scene, shotState)));
                timeline.play();
            } catch (Throwable error) {
                fail(error);
            }
        }

        /** Empty-data variants get their own isolated database; populated shots share one. */
        private AppState stateFor(Shot shot) {
            if (!shot.emptyFixture) {
                return state;
            }
            if (emptyState == null) {
                try {
                    emptyData = Files.createTempDirectory("tetherolide-shots-empty-");
                    emptyState = AppState.create(emptyData);
                } catch (Exception error) {
                    throw new IllegalStateException("Could not create the empty fixture", error);
                }
            }
            return emptyState;
        }

        private void fail(Throwable error) {
            String where = index < shots.length ? " " + shots[index].file : "";
            System.err.println("SNAPSHOT FAILED" + where + ": " + error);
            error.printStackTrace(System.err);
            closeFixtures();
            Platform.exit();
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
            closeFixtures();
            Platform.exit();
        }

        /** Closes both fixtures exactly once, whichever exit path runs first. */
        private void closeFixtures() {
            if (closed) {
                return;
            }
            closed = true;
            state.close();
            if (emptyState != null) {
                emptyState.close();
            }
            deleteTree(data);
            if (emptyData != null) {
                deleteTree(emptyData);
            }
        }

        static void deleteTree(Path root) {
            try {
                Files.walkFileTree(root, new DeleteVisitor());
            } catch (IOException error) {
                System.err.println("Could not remove " + root + ": " + error);
            }
        }
    }

    // Window sizes accepted by the capture harness. Every size is clamped to the
    // 640x460 minimum the application stage enforces and to a memory-safe maximum.
    private static final int MIN_WIDTH = 640;
    private static final int MIN_HEIGHT = 460;
    private static final int MAX_DIMENSION = 4096;
    private static final int BASE_WIDTH = 1440;
    private static final int BASE_HEIGHT = 900;
    private static final int NARROW_WIDTH = 700;
    private static final int NARROW_HEIGHT = 620;
    private static final int[][] SIZES = {
        {1280, 720}, {1440, 900}, {1920, 1080}, {2560, 1440}
    };
    private static final String[] WORKSPACES = {
        "Chat", "Edit", "Agents", "Models", "Library", "Providers",
        "Integrations", "Usage", "Data", "Diagnostics", "Settings"
    };
    private static final String[] LIGHT_WORKSPACES = {"Library", "Agents"};
    private static final String[] NARROW_WORKSPACES = {"Library", "Chat"};
    private static final String[] FIXTURE_WORKSPACES = {"Library", "Chat"};

    private static Shot[] buildShots(String mode) {
        // Error states are not captured: the fixture has no deterministic public
        // way to inject one (failures surface asynchronously as notifications or
        // modal dialogs), so an error snapshot would be flaky rather than useful.
        boolean full = "full".equals(mode);
        ArrayList<Shot> shots = new ArrayList<Shot>();
        if (full) {
            for (int workspace = 0; workspace < WORKSPACES.length; workspace++) {
                for (int size = 0; size < SIZES.length; size++) {
                    shots.add(screen(WORKSPACES[workspace], false,
                        SIZES[size][0], SIZES[size][1], "populated", false));
                }
            }
        } else {
            for (int workspace = 0; workspace < WORKSPACES.length; workspace++) {
                shots.add(screen(WORKSPACES[workspace], false,
                    BASE_WIDTH, BASE_HEIGHT, "populated", false));
            }
        }

        if (full) {
            for (int workspace = 0; workspace < WORKSPACES.length; workspace++) {
                shots.add(screen(WORKSPACES[workspace], true,
                    BASE_WIDTH, BASE_HEIGHT, "populated", false));
            }
        } else {
            for (int workspace = 0; workspace < LIGHT_WORKSPACES.length; workspace++) {
                shots.add(screen(LIGHT_WORKSPACES[workspace], true,
                    BASE_WIDTH, BASE_HEIGHT, "populated", false));
            }
        }

        for (int workspace = 0; workspace < NARROW_WORKSPACES.length; workspace++) {
            shots.add(screen(NARROW_WORKSPACES[workspace], false,
                NARROW_WIDTH, NARROW_HEIGHT, "populated", false));
            shots.add(screen(NARROW_WORKSPACES[workspace], true,
                NARROW_WIDTH, NARROW_HEIGHT, "populated", false));
        }

        int fixtureThemes = full ? 2 : 1;
        for (int workspace = 0; workspace < FIXTURE_WORKSPACES.length; workspace++) {
            for (int theme = 0; theme < fixtureThemes; theme++) {
                shots.add(screen(FIXTURE_WORKSPACES[workspace], theme == 1,
                    BASE_WIDTH, BASE_HEIGHT, "empty", true));
            }
        }

        shots.add(new Shot("favicon-preview.png", "", 256, 256, false, true, false));

        if (shots.size() > Session.MAX_SHOTS) {
            throw new IllegalStateException("Capture set has " + shots.size()
                + " shots; the harness is bounded to " + Session.MAX_SHOTS);
        }
        return shots.toArray(new Shot[shots.size()]);
    }

    private static Shot screen(String workspace, boolean light, int width, int height,
            String dataState, boolean emptyFixture) {
        int clampedWidth = clamp(width, MIN_WIDTH, MAX_DIMENSION);
        int clampedHeight = clamp(height, MIN_HEIGHT, MAX_DIMENSION);
        String file = shotName(workspace, light, clampedWidth, clampedHeight, dataState);
        return new Shot(file, workspace, clampedWidth, clampedHeight, light, false,
            emptyFixture);
    }

    /** File names encode workspace, theme, size and fixture state. */
    private static String shotName(String workspace, boolean light, int width, int height,
            String dataState) {
        return workspace.toLowerCase(Locale.ROOT) + "-" + (light ? "light" : "dark")
            + "-" + width + "x" + height + "-" + dataState + ".png";
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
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

    private static class SettleAction implements EventHandler<ActionEvent> {
        private static final int MAX_DIAGNOSTICS_RETRIES = 150;

        private final Session session;
        private final Shot shot;
        private final Scene scene;
        private final AppState shotState;
        private int diagnosticsRetries;

        SettleAction(Session value, Shot item, Scene valueScene, AppState stateValue) {
            this.session = value;
            this.shot = item;
            this.scene = valueScene;
            this.shotState = stateValue;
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
                session.fail(error);
            }
        }

        private void assertSettingsThemeMatchesCapture() {
            if (!"Settings".equals(shot.environment)) {
                return;
            }
            if (!ThemeManager.areThemeControlsSynchronized(shotState)) {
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
        final boolean emptyFixture;

        Shot(String fileName, String environmentName, int wide, int high,
                boolean lightTheme, boolean icon, boolean emptyData) {
            this.file = fileName;
            this.environment = environmentName;
            this.width = wide;
            this.height = high;
            this.light = lightTheme;
            this.iconOnly = icon;
            this.emptyFixture = emptyData;
        }
    }
}
