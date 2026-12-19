package com.tetherolide.ui.icons;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Path;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.transform.Affine;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Parses a bounded subset of SVG into JavaFX shapes.
 *
 * <p>Supported elements: svg, g, path, circle, rect, line, polyline, polygon.
 * Supported attributes: fill, stroke, stroke-width, opacity, transform
 * (translate/scale) and viewBox. Anything else is ignored, never fatal.</p>
 */
public final class SvgIconParser {

    /** Largest SVG document accepted, in characters. */
    public static final int MAX_DOCUMENT_LENGTH = 256 * 1024;
    /** Largest number of XML elements accepted in one document. */
    public static final int MAX_ELEMENTS = 2000;
    private static final int MAX_POINTS = 2048;

    private SvgIconParser() {
    }

    public static Group parse(String svg) {
        if (svg == null) {
            throw new IllegalArgumentException("SVG source is required");
        }
        if (svg.length() > MAX_DOCUMENT_LENGTH) {
            throw new IllegalArgumentException(
                "SVG source exceeds " + MAX_DOCUMENT_LENGTH + " characters");
        }
        Element root = readRoot(svg);
        if (!"svg".equals(localName(root))) {
            throw new IllegalArgumentException("Root element must be <svg>");
        }
        Group group = new Group();
        group.getStyleClass().add("icon");
        Style rootStyle = styleFor(root, new Style());
        int[] budget = new int[] { MAX_ELEMENTS };
        budget[0]--;
        Affine origin = viewBoxOrigin(root);
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            org.w3c.dom.Node child = children.item(i);
            if (child instanceof Element) {
                append((Element) child, group, rootStyle, budget, origin);
            }
        }
        return group;
    }

    private static Element readRoot(String svg) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
            setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
            setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document document = builder.parse(new InputSource(new StringReader(svg)));
            return document.getDocumentElement();
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid SVG document: " + error.getMessage(), error);
        }
    }

    private static void setFeature(DocumentBuilderFactory factory, String name, boolean value) {
        try {
            factory.setFeature(name, value);
        } catch (Exception ignored) {
            // The parser implementation may not know this feature; secure processing still applies.
        }
    }

    private static void append(Element element, Group parent, Style inherited,
            int[] budget, Affine transform) {
        budget[0]--;
        if (budget[0] < 0) {
            throw new IllegalArgumentException("SVG exceeds " + MAX_ELEMENTS + " elements");
        }
        String name = localName(element);
        Style style = styleFor(element, inherited);
        Affine ownTransform = compose(transform, parseTransform(element.getAttribute("transform")));
        if ("g".equals(name)) {
            Group group = new Group();
            parent.getChildren().add(group);
            NodeList children = element.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                org.w3c.dom.Node child = children.item(i);
                if (child instanceof Element) {
                    append((Element) child, group, style, budget, ownTransform);
                }
            }
            return;
        }
        Node shape = createShape(element, name, style, ownTransform);
        if (shape != null) {
            parent.getChildren().add(shape);
        }
    }

    private static Node createShape(Element element, String name, Style style, Affine transform) {
        Shape shape;
        if ("path".equals(name)) {
            Path path = new Path();
            path.getElements().addAll(SvgPathParser.parse(element.getAttribute("d")));
            shape = path;
        } else if ("circle".equals(name)) {
            shape = new Circle(length(element, "cx", 0), length(element, "cy", 0),
                length(element, "r", 0));
        } else if ("rect".equals(name)) {
            Rectangle rectangle = new Rectangle(length(element, "x", 0), length(element, "y", 0),
                length(element, "width", 0), length(element, "height", 0));
            double radius = length(element, "rx", 0);
            if (radius > 0) {
                rectangle.setArcWidth(radius * 2);
                rectangle.setArcHeight(radius * 2);
            }
            shape = rectangle;
        } else if ("line".equals(name)) {
            shape = new Line(length(element, "x1", 0), length(element, "y1", 0),
                length(element, "x2", 0), length(element, "y2", 0));
        } else if ("polyline".equals(name)) {
            shape = new Polyline(points(element));
        } else if ("polygon".equals(name)) {
            shape = new Polygon(points(element));
        } else {
            // why: unsupported SVG element names are skipped.
            return null;
        }
        applyStyle(shape, style);
        if (!transform.isIdentity()) {
            shape.getTransforms().add(transform);
        }
        return shape;
    }

    private static void applyStyle(Shape shape, Style style) {
        if (style.strokePainted) {
            shape.getStyleClass().add("icon-stroke");
            shape.setStrokeWidth(style.strokeWidth);
        } else {
            shape.setStroke(null);
            shape.setStrokeWidth(0);
        }
        if (style.fillPainted) {
            shape.getStyleClass().add("icon-fill");
        } else {
            shape.setFill(null);
        }
        if (style.opacity < 1) {
            shape.setOpacity(style.opacity);
        }
    }

    private static Style styleFor(Element element, Style inherited) {
        Style style = new Style(inherited);
        String fill = element.getAttribute("fill").trim();
        if (fill.length() > 0) {
            style.fillPainted = !"none".equals(fill);
        }
        String stroke = element.getAttribute("stroke").trim();
        if (stroke.length() > 0) {
            style.strokePainted = !"none".equals(stroke);
        }
        String width = element.getAttribute("stroke-width").trim();
        if (width.length() > 0) {
            style.strokeWidth = parseNumber(width, inherited.strokeWidth);
        }
        String opacity = element.getAttribute("opacity").trim();
        if (opacity.length() > 0) {
            style.opacity = inherited.opacity * parseNumber(opacity, 1);
            if (style.opacity < 0) {
                style.opacity = 0;
            } else if (style.opacity > 1) {
                style.opacity = 1;
            }
        }
        return style;
    }

    private static Affine viewBoxOrigin(Element root) {
        String viewBox = root.getAttribute("viewBox").trim();
        if (viewBox.length() == 0) {
            return new Affine();
        }
        String[] parts = viewBox.split("[\\s,]+");
        if (parts.length != 4) {
            return new Affine();
        }
        double minX = parseNumber(parts[0], 0);
        double minY = parseNumber(parts[1], 0);
        return new Affine(1, 0, -minX, 0, 1, -minY);
    }

    private static Affine parseTransform(String value) {
        Affine result = new Affine();
        if (value == null || value.trim().isEmpty()) {
            return result;
        }
        int index = 0;
        while (index < value.length()) {
            char next = value.charAt(index);
            if (Character.isWhitespace(next) || next == ',') {
                index++;
                continue;
            }
            int open = value.indexOf('(', index);
            if (open < 0) {
                return result;
            }
            int close = value.indexOf(')', open);
            if (close < 0) {
                return result;
            }
            String function = value.substring(index, open).trim();
            double[] numbers = numbers(value.substring(open + 1, close));
            if ("translate".equals(function) && numbers.length >= 1) {
                double y = numbers.length >= 2 ? numbers[1] : 0;
                result.append(new Affine(1, 0, numbers[0], 0, 1, y));
            } else if ("scale".equals(function) && numbers.length >= 1) {
                double y = numbers.length >= 2 ? numbers[1] : numbers[0];
                result.append(new Affine(numbers[0], 0, 0, 0, y, 0));
            }
            index = close + 1;
        }
        return result;
    }

    private static Affine compose(Affine parent, Affine child) {
        Affine result = new Affine(parent);
        result.append(child);
        return result;
    }

    private static double[] points(Element element) {
        double[] values = numbers(element.getAttribute("points"));
        if (values.length > MAX_POINTS) {
            throw new IllegalArgumentException("SVG has more than " + MAX_POINTS + " points");
        }
        return values;
    }

    private static double[] numbers(String value) {
        if (value == null || value.trim().isEmpty()) {
            return new double[0];
        }
        String[] parts = value.trim().split("[\\s,]+");
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = parseNumber(parts[i], 0);
        }
        return values;
    }

    private static double length(Element element, String name, double fallback) {
        String value = element.getAttribute(name).trim();
        if (value.length() == 0) {
            return fallback;
        }
        return parseNumber(value, fallback);
    }

    private static double parseNumber(String value, double fallback) {
        String cleaned = value.trim();
        if (cleaned.endsWith("px")) {
            cleaned = cleaned.substring(0, cleaned.length() - 2).trim();
        }
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private static String localName(Element element) {
        String name = element.getLocalName();
        if (name == null) {
            name = element.getNodeName();
        }
        int colon = name.indexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        return name;
    }

    private static final class Style {
        private boolean fillPainted = true;
        private boolean strokePainted;
        private double strokeWidth = 1;
        private double opacity = 1;

        private Style() {
        }

        private Style(Style parent) {
            fillPainted = parent.fillPainted;
            strokePainted = parent.strokePainted;
            strokeWidth = parent.strokeWidth;
            opacity = parent.opacity;
        }
    }
}
