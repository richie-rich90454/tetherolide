package com.tetherolide.ui.icons;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.Circle;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.QuadCurveTo;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.transform.Transform;

/**
 * Loads cataloged SVG icons, caches parsed trees per resource and theme
 * variant, and hands out fresh copies so one node never gets two parents.
 */
public final class SvgIconLoader {

    public static final int CACHE_CAPACITY = 128;
    private static final String THEME_PROPERTY = "tether.icon.theme";
    private static final Map<String, Group> CACHE =
        new LinkedHashMap<String, Group>(16, 0.75f, true);
    private static String themeVariant = normalize(System.getProperty(THEME_PROPERTY, "dark"));

    private SvgIconLoader() {
    }

    /** Returns a fresh icon tree for a cataloged name, or null when unknown. */
    public static Group create(String name) {
        return create(name, themeVariant);
    }

    /** Returns a fresh icon tree for an explicit "light" or "dark" variant. */
    public static Group create(String name, String variant) {
        String resource = SvgIconCatalog.resourceFor(name);
        if (resource == null) {
            // why: the name is not in the catalog.
            return null;
        }
        String key = resource + "|" + normalize(variant);
        Group cached;
        synchronized (CACHE) {
            cached = CACHE.get(key);
        }
        if (cached == null) {
            String source = read(resource);
            if (source == null) {
                // why: the catalog entry has no readable resource.
                return null;
            }
            cached = SvgIconParser.parse(source);
            synchronized (CACHE) {
                CACHE.put(key, cached);
                while (CACHE.size() > CACHE_CAPACITY) {
                    Iterator<String> eldest = CACHE.keySet().iterator();
                    if (eldest.hasNext()) {
                        CACHE.remove(eldest.next());
                    }
                }
            }
        }
        return (Group) copy(cached);
    }

    public static void setThemeVariant(String variant) {
        themeVariant = normalize(variant);
    }

    public static String getThemeVariant() {
        return themeVariant;
    }

    static int cachedEntryCount() {
        synchronized (CACHE) {
            return CACHE.size();
        }
    }

    static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private static String normalize(String variant) {
        return "light".equals(variant) ? "light" : "dark";
    }

    private static String read(String resource) {
        InputStream stream = SvgIconLoader.class.getResourceAsStream("/" + resource);
        if (stream == null) {
            // why: the resource is missing from the classpath.
            return null;
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read = stream.read(buffer);
            while (read >= 0) {
                total += read;
                if (total > SvgIconParser.MAX_DOCUMENT_LENGTH) {
                    throw new IllegalArgumentException(
                        "SVG resource exceeds " + SvgIconParser.MAX_DOCUMENT_LENGTH + " bytes: "
                            + resource);
                }
                output.write(buffer, 0, read);
                read = stream.read(buffer);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read icon: " + resource, error);
        } finally {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Nothing useful can be done while closing a read-only stream.
            }
        }
    }

    /** Deep-copies the supported shape tree, since JavaFX nodes have one parent. */
    static Node copy(Node node) {
        if (node instanceof Group) {
            Group source = (Group) node;
            Group target = new Group();
            copyCommon(source, target);
            for (int i = 0; i < source.getChildren().size(); i++) {
                target.getChildren().add(copy(source.getChildren().get(i)));
            }
            return target;
        }
        if (node instanceof Circle) {
            Circle source = (Circle) node;
            Circle target = new Circle(source.getCenterX(), source.getCenterY(), source.getRadius());
            copyShape(source, target);
            return target;
        }
        if (node instanceof Rectangle) {
            Rectangle source = (Rectangle) node;
            Rectangle target = new Rectangle(source.getX(), source.getY(),
                source.getWidth(), source.getHeight());
            target.setArcWidth(source.getArcWidth());
            target.setArcHeight(source.getArcHeight());
            copyShape(source, target);
            return target;
        }
        if (node instanceof Line) {
            Line source = (Line) node;
            Line target = new Line(source.getStartX(), source.getStartY(),
                source.getEndX(), source.getEndY());
            copyShape(source, target);
            return target;
        }
        if (node instanceof Polyline) {
            Polyline source = (Polyline) node;
            Polyline target = new Polyline();
            for (int i = 0; i < source.getPoints().size(); i++) {
                target.getPoints().add(source.getPoints().get(i));
            }
            copyShape(source, target);
            return target;
        }
        if (node instanceof Polygon) {
            Polygon source = (Polygon) node;
            Polygon target = new Polygon();
            for (int i = 0; i < source.getPoints().size(); i++) {
                target.getPoints().add(source.getPoints().get(i));
            }
            copyShape(source, target);
            return target;
        }
        if (node instanceof Path) {
            return copyPath((Path) node);
        }
        throw new IllegalArgumentException("Unsupported icon node: " + node.getClass().getName());
    }

    private static Path copyPath(Path source) {
        Path target = new Path();
        for (int i = 0; i < source.getElements().size(); i++) {
            target.getElements().add(copyElement(source.getElements().get(i)));
        }
        copyShape(source, target);
        return target;
    }

    private static PathElement copyElement(PathElement element) {
        if (element instanceof MoveTo) {
            MoveTo source = (MoveTo) element;
            return new MoveTo(source.getX(), source.getY());
        }
        if (element instanceof LineTo) {
            LineTo source = (LineTo) element;
            return new LineTo(source.getX(), source.getY());
        }
        if (element instanceof QuadCurveTo) {
            QuadCurveTo source = (QuadCurveTo) element;
            return new QuadCurveTo(source.getControlX(), source.getControlY(),
                source.getX(), source.getY());
        }
        if (element instanceof CubicCurveTo) {
            CubicCurveTo source = (CubicCurveTo) element;
            return new CubicCurveTo(source.getControlX1(), source.getControlY1(),
                source.getControlX2(), source.getControlY2(), source.getX(), source.getY());
        }
        if (element instanceof ClosePath) {
            return new ClosePath();
        }
        throw new IllegalArgumentException("Unsupported path element: "
            + element.getClass().getName());
    }

    private static void copyShape(Shape source, Shape target) {
        target.setFill(source.getFill());
        target.setStroke(source.getStroke());
        target.setStrokeWidth(source.getStrokeWidth());
        copyCommon(source, target);
    }

    private static void copyCommon(Node source, Node target) {
        target.getStyleClass().addAll(source.getStyleClass());
        target.setOpacity(source.getOpacity());
        for (int i = 0; i < source.getTransforms().size(); i++) {
            Transform transform = source.getTransforms().get(i);
            target.getTransforms().add(new javafx.scene.transform.Affine(transform));
        }
    }
}
