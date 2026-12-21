package com.tetherolide.ui.components;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;

/** Small original line icons drawn with JavaFX shapes, so no renderer or font is required. */
public final class AppIcons {

    /** Coordinate space the bundled SVG files are authored in. */
    private static final double SVG_UNITS = 24.0;

    private AppIcons() {
    }

    public static Node create(String name) {
        Group group = new Group();
        group.getStyleClass().add("icon");
        boolean drawn = drawPrimary(group, name) || drawSecondary(group, name)
            || drawTertiary(group, name);
        if (!drawn) {
            Group svg = com.tetherolide.ui.icons.SvgIconLoader.create(name);
            if (svg != null) {
                // SVG icons are 24-unit artwork; match the 20-unit hand-drawn set.
                double scale = DesignTokens.ICON_LARGE / SVG_UNITS;
                svg.getTransforms().add(new Scale(scale, scale));
                return svg;
            }
            group.getChildren().add(outline(4, 4, 12, 12));
        }
        return group;
    }

    private static boolean drawPrimary(Group group, String name) {
        if ("chat".equals(name)) {
            group.getChildren().add(outline(2, 3, 16, 12));
            group.getChildren().add(stroke(6, 15, 4, 18));
        } else if ("edit".equals(name)) {
            group.getChildren().add(stroke(4, 16, 16, 4));
            group.getChildren().add(stroke(3, 17, 6, 17));
            group.getChildren().add(stroke(13, 3, 17, 7));
        } else if ("agents".equals(name)) {
            group.getChildren().add(outline(5, 7, 10, 10));
            group.getChildren().add(stroke(10, 3, 10, 7));
            group.getChildren().add(dot(8, 12));
            group.getChildren().add(dot(12, 12));
        } else if ("models".equals(name)) {
            group.getChildren().add(polygon(10, 2, 18, 7, 10, 12, 2, 7));
            group.getChildren().add(stroke(2, 13, 10, 18));
            group.getChildren().add(stroke(18, 13, 10, 18));
        } else if ("library".equals(name)) {
            group.getChildren().add(outline(3, 3, 6, 14));
            group.getChildren().add(outline(10, 3, 6, 14));
            group.getChildren().add(stroke(3, 3, 9, 2));
        } else if ("document".equals(name)) {
            group.getChildren().add(outline(4, 2, 12, 16));
            group.getChildren().add(stroke(7, 8, 13, 8));
            group.getChildren().add(stroke(7, 11, 13, 11));
            group.getChildren().add(stroke(7, 14, 11, 14));
        } else if ("providers".equals(name)) {
            group.getChildren().add(dot(10, 6));
            group.getChildren().add(stroke(10, 9, 10, 17));
            group.getChildren().add(stroke(4, 13, 10, 17));
            group.getChildren().add(stroke(16, 13, 10, 17));
        } else if ("integrations".equals(name)) {
            group.getChildren().add(outline(2, 8, 6, 6));
            group.getChildren().add(outline(12, 8, 6, 6));
            group.getChildren().add(stroke(8, 11, 12, 11));
            group.getChildren().add(stroke(5, 14, 5, 17));
            group.getChildren().add(stroke(15, 14, 15, 17));
        } else {
            return false;
        }
        return true;
    }

    private static boolean drawSecondary(Group group, String name) {
        if ("usage".equals(name)) {
            group.getChildren().add(stroke(3, 17, 3, 10));
            group.getChildren().add(stroke(8, 17, 8, 5));
            group.getChildren().add(stroke(13, 17, 13, 12));
            group.getChildren().add(stroke(18, 17, 18, 3));
        } else if ("diagnostics".equals(name)) {
            group.getChildren().add(ring(10, 10, 7));
            group.getChildren().add(stroke(10, 10, 10, 5));
            group.getChildren().add(stroke(10, 10, 14, 12));
        } else if ("settings".equals(name)) {
            group.getChildren().add(ring(10, 10, 6));
            group.getChildren().add(stroke(10, 1, 10, 4));
            group.getChildren().add(stroke(10, 16, 10, 19));
            group.getChildren().add(stroke(1, 10, 4, 10));
            group.getChildren().add(stroke(16, 10, 19, 10));
        } else if ("plus".equals(name)) {
            group.getChildren().add(stroke(10, 4, 10, 16));
            group.getChildren().add(stroke(4, 10, 16, 10));
        } else if ("send".equals(name)) {
            group.getChildren().add(polygon(2, 3, 18, 10, 2, 17, 6, 10));
        } else if ("stop".equals(name)) {
            group.getChildren().add(outline(5, 5, 10, 10));
        } else if ("search".equals(name)) {
            group.getChildren().add(ring(8, 8, 5));
            group.getChildren().add(stroke(12, 12, 17, 17));
        } else if ("attach".equals(name)) {
            group.getChildren().add(stroke(5, 15, 15, 5));
            group.getChildren().add(stroke(4, 8, 4, 16));
            group.getChildren().add(stroke(4, 16, 12, 16));
        } else if ("theme".equals(name)) {
            group.getChildren().add(ring(10, 10, 6));
            group.getChildren().add(dot(12, 8));
        } else if ("folder".equals(name)) {
            group.getChildren().add(stroke(2, 6, 8, 6));
            group.getChildren().add(outline(2, 6, 16, 11));
        } else if ("tag".equals(name)) {
            group.getChildren().add(polygon(3, 5, 11, 3, 18, 10, 10, 18, 3, 11));
            group.getChildren().add(dot(7, 8));
        } else if ("star".equals(name)) {
            group.getChildren().add(polygon(10, 2, 12, 8, 18, 8, 13, 12, 15, 18,
                10, 14, 5, 18, 7, 12, 2, 8, 8, 8));
        } else if ("star-filled".equals(name)) {
            group.getChildren().add(filledPolygon(10, 2, 12, 8, 18, 8, 13, 12, 15, 18,
                10, 14, 5, 18, 7, 12, 2, 8, 8, 8));
        } else if ("more".equals(name)) {
            group.getChildren().add(dot(4, 10));
            group.getChildren().add(dot(10, 10));
            group.getChildren().add(dot(16, 10));
        } else {
            return false;
        }
        return true;
    }

    private static boolean drawTertiary(Group group, String name) {
        if ("archive".equals(name)) {
            group.getChildren().add(outline(3, 5, 14, 12));
            group.getChildren().add(stroke(2, 3, 18, 3));
            group.getChildren().add(stroke(7, 9, 13, 9));
        } else if ("export".equals(name)) {
            group.getChildren().add(stroke(10, 13, 10, 3));
            group.getChildren().add(stroke(6, 7, 10, 3));
            group.getChildren().add(stroke(14, 7, 10, 3));
            group.getChildren().add(stroke(4, 12, 4, 17));
            group.getChildren().add(stroke(4, 17, 16, 17));
            group.getChildren().add(stroke(16, 17, 16, 12));
        } else {
            return false;
        }
        return true;
    }

    private static Rectangle outline(double x, double y, double width, double height) {
        Rectangle shape = new Rectangle(x, y, width, height);
        shape.getStyleClass().add("icon-stroke");
        return shape;
    }

    private static Line stroke(double startX, double startY, double endX, double endY) {
        Line line = new Line(startX, startY, endX, endY);
        line.getStyleClass().add("icon-stroke");
        return line;
    }

    private static Circle dot(double centerX, double centerY) {
        Circle circle = new Circle(centerX, centerY, 1.5);
        circle.getStyleClass().add("icon-fill");
        return circle;
    }

    private static Circle ring(double centerX, double centerY, double radius) {
        Circle circle = new Circle(centerX, centerY, radius);
        circle.getStyleClass().add("icon-stroke");
        return circle;
    }

    private static Polygon polygon(double... points) {
        Polygon shape = new Polygon(points);
        shape.getStyleClass().add("icon-stroke");
        return shape;
    }

    private static Polygon filledPolygon(double... points) {
        Polygon shape = new Polygon(points);
        shape.getStyleClass().add("icon-fill");
        return shape;
    }
}
