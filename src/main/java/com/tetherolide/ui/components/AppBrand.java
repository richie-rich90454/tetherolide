package com.tetherolide.ui.components;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/** Draws a compact monochrome Tetherolide mark for the operating-system window icon. */
public final class AppBrand {

    private AppBrand() {
    }

    public static Image icon(int size) {
        Canvas canvas = new Canvas(size, size);
        GraphicsContext context = canvas.getGraphicsContext2D();
        double scale = size / 64.0;
        context.save();
        context.scale(scale, scale);
        context.setFill(Color.web("#242320"));
        context.fillRoundRect(0, 0, 64, 64, 20, 20);
        context.setStroke(Color.web("#c6a477"));
        context.setLineWidth(1.5);
        context.strokeRoundRect(1, 1, 62, 62, 20, 20);
        context.setFill(Color.web("#f0eee8"));
        context.setFont(Font.font("Noto Sans", FontWeight.BOLD, 38));
        context.setTextAlign(TextAlignment.CENTER);
        context.setTextBaseline(VPos.CENTER);
        context.fillText("T", 32, 32);
        context.restore();
        return canvas.snapshot(null, null);
    }
}
