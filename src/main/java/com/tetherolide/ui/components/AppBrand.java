package com.tetherolide.ui.components;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.TextAlignment;

/**
 * Draws the Tetherolide mark with JavaFX vector shapes so the window icon matches
 * favicon.svg without embedding a browser or a raster asset.
 */
public final class AppBrand {

    private static final Stop[] TETHER_STOPS = {
        new Stop(0.0, Color.web("#5b8dd6")),
        new Stop(0.55, Color.web("#6ea8fe")),
        new Stop(1.0, Color.web("#a5d6ff"))
    };

    private static final Stop[] NODE_STOPS = {
        new Stop(0.0, Color.web("#cfe6ff")),
        new Stop(1.0, Color.web("#6ea8fe"))
    };

    private AppBrand() {
    }

    public static Image icon(int size) {
        Canvas canvas = new Canvas(size, size);
        draw(canvas.getGraphicsContext2D(), size);
        return canvas.snapshot(null, null);
    }

    private static void draw(GraphicsContext context, double size) {
        double scale = size / 64.0;
        context.save();
        context.scale(scale, scale);
        LinearGradient tether = new LinearGradient(0, 0, 64, 64, false,
            CycleMethod.NO_CYCLE, TETHER_STOPS);
        LinearGradient node = new LinearGradient(0, 38, 0, 58, false,
            CycleMethod.NO_CYCLE, NODE_STOPS);

        context.setFill(Color.web("#0d1117"));
        context.fillRoundRect(0, 0, 64, 64, 28, 28);
        context.setStroke(Color.web("#27313d"));
        context.setLineWidth(1.5);
        context.strokeRoundRect(1, 1, 62, 62, 26, 26);

        context.setStroke(tether);
        context.setLineWidth(7);
        context.setLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        context.beginPath();
        context.moveTo(13, 24);
        context.quadraticCurveTo(32, 12, 51, 24);
        context.stroke();
        context.beginPath();
        context.moveTo(32, 20);
        context.lineTo(32, 38);
        context.stroke();

        context.setFill(node);
        context.fillPolygon(new double[]{32, 42, 32, 22}, new double[]{38, 48, 58, 48}, 4);
        context.setFill(Color.web("#0d1117"));
        context.fillPolygon(new double[]{32, 36, 32, 28}, new double[]{44, 48, 52, 48}, 4);
        context.restore();
    }
}
