package com.tetherolide.ui.icons;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;
import javafx.scene.shape.QuadCurveTo;

/**
 * Converts the "d" attribute of an SVG path into JavaFX path elements.
 *
 * <p>Supported commands: M m L l H h V v C c S s Q q T t A a Z z. Everything
 * else is rejected before it can allocate unbounded work.</p>
 */
final class SvgPathParser {

    /** Hard cap on the raw path data length accepted from one element. */
    static final int MAX_PATH_DATA = 8192;
    /** Hard cap on the number of drawing commands accepted from one element. */
    static final int MAX_COMMANDS = 4096;

    private final String data;
    private final List<PathElement> elements = new ArrayList<PathElement>();
    private int index;
    private int commands;
    private double currentX;
    private double currentY;
    private double startX;
    private double startY;
    private double lastControlX;
    private double lastControlY;
    private char lastCommand;

    private SvgPathParser(String data) {
        this.data = data;
    }

    static List<PathElement> parse(String data) {
        if (data == null || data.trim().isEmpty()) {
            return new ArrayList<PathElement>();
        }
        if (data.length() > MAX_PATH_DATA) {
            throw new IllegalArgumentException("SVG path data exceeds " + MAX_PATH_DATA + " characters");
        }
        SvgPathParser parser = new SvgPathParser(data);
        parser.run();
        return parser.elements;
    }

    private void run() {
        char command = 0;
        while (true) {
            skipSeparators();
            if (index >= data.length()) {
                return;
            }
            char next = data.charAt(index);
            if (isCommand(next)) {
                command = next;
                index++;
            } else if (command == 0) {
                throw new IllegalArgumentException("SVG path data must start with a command");
            } else if (command == 'M') {
                command = 'L';
            } else if (command == 'm') {
                command = 'l';
            } else if (command == 'Z' || command == 'z') {
                throw new IllegalArgumentException("Numbers after a close command are not supported");
            }
            execute(command);
        }
    }

    private void execute(char command) {
        commands++;
        if (commands > MAX_COMMANDS) {
            throw new IllegalArgumentException("SVG path exceeds " + MAX_COMMANDS + " commands");
        }
        char upper = Character.toUpperCase(command);
        boolean relative = Character.isLowerCase(command);
        if (upper == 'M') {
            moveTo(relative);
        } else if (upper == 'L' || upper == 'H' || upper == 'V') {
            executeLine(upper, relative);
        } else if (upper == 'C' || upper == 'S' || upper == 'Q' || upper == 'T') {
            executeCurve(upper, relative);
        } else if (upper == 'A') {
            arc(relative);
        } else if (upper == 'Z') {
            close();
        } else {
            throw new IllegalArgumentException("Unsupported SVG path command: " + command);
        }
    }

    private void executeLine(char upper, boolean relative) {
        if (upper == 'L') {
            lineTo(relative);
        } else if (upper == 'H') {
            horizontal(relative);
        } else {
            vertical(relative);
        }
    }

    private void executeCurve(char upper, boolean relative) {
        if (upper == 'C') {
            cubic(relative);
        } else if (upper == 'S') {
            smoothCubic(relative);
        } else if (upper == 'Q') {
            quadratic(relative);
        } else {
            smoothQuadratic(relative);
        }
    }

    private void moveTo(boolean relative) {
        double x = number();
        double y = number();
        if (relative) {
            x += currentX;
            y += currentY;
        }
        elements.add(new MoveTo(x, y));
        currentX = x;
        currentY = y;
        startX = x;
        startY = y;
        lastCommand = relative ? 'm' : 'M';
    }

    private void lineTo(boolean relative) {
        double x = number();
        double y = number();
        if (relative) {
            x += currentX;
            y += currentY;
        }
        elements.add(new LineTo(x, y));
        currentX = x;
        currentY = y;
        lastCommand = relative ? 'l' : 'L';
    }

    private void horizontal(boolean relative) {
        double x = number();
        if (relative) {
            x += currentX;
        }
        elements.add(new LineTo(x, currentY));
        currentX = x;
        lastCommand = relative ? 'h' : 'H';
    }

    private void vertical(boolean relative) {
        double y = number();
        if (relative) {
            y += currentY;
        }
        elements.add(new LineTo(currentX, y));
        currentY = y;
        lastCommand = relative ? 'v' : 'V';
    }

    private void cubic(boolean relative) {
        double x1 = number();
        double y1 = number();
        double x2 = number();
        double y2 = number();
        double x = number();
        double y = number();
        if (relative) {
            x1 += currentX; y1 += currentY;
            x2 += currentX; y2 += currentY;
            x += currentX; y += currentY;
        }
        elements.add(new CubicCurveTo(x1, y1, x2, y2, x, y));
        lastControlX = x2;
        lastControlY = y2;
        currentX = x;
        currentY = y;
        lastCommand = relative ? 'c' : 'C';
    }

    private void smoothCubic(boolean relative) {
        double x2 = number();
        double y2 = number();
        double x = number();
        double y = number();
        if (relative) {
            x2 += currentX; y2 += currentY;
            x += currentX; y += currentY;
        }
        double x1 = currentX;
        double y1 = currentY;
        if (lastCommand == 'c' || lastCommand == 'C' || lastCommand == 's' || lastCommand == 'S') {
            x1 = 2 * currentX - lastControlX;
            y1 = 2 * currentY - lastControlY;
        }
        elements.add(new CubicCurveTo(x1, y1, x2, y2, x, y));
        lastControlX = x2;
        lastControlY = y2;
        currentX = x;
        currentY = y;
        lastCommand = relative ? 's' : 'S';
    }

    private void quadratic(boolean relative) {
        double x1 = number();
        double y1 = number();
        double x = number();
        double y = number();
        if (relative) {
            x1 += currentX; y1 += currentY;
            x += currentX; y += currentY;
        }
        elements.add(new QuadCurveTo(x1, y1, x, y));
        lastControlX = x1;
        lastControlY = y1;
        currentX = x;
        currentY = y;
        lastCommand = relative ? 'q' : 'Q';
    }

    private void smoothQuadratic(boolean relative) {
        double x = number();
        double y = number();
        if (relative) {
            x += currentX;
            y += currentY;
        }
        double x1 = currentX;
        double y1 = currentY;
        if (lastCommand == 'q' || lastCommand == 'Q' || lastCommand == 't' || lastCommand == 'T') {
            x1 = 2 * currentX - lastControlX;
            y1 = 2 * currentY - lastControlY;
        }
        elements.add(new QuadCurveTo(x1, y1, x, y));
        lastControlX = x1;
        lastControlY = y1;
        currentX = x;
        currentY = y;
        lastCommand = relative ? 't' : 'T';
    }

    private void close() {
        elements.add(new ClosePath());
        currentX = startX;
        currentY = startY;
        lastCommand = 'z';
    }

    private void arc(boolean relative) {
        double rx = number();
        double ry = number();
        double rotation = number();
        boolean largeArc = flag();
        boolean sweep = flag();
        double x = number();
        double y = number();
        if (relative) {
            x += currentX;
            y += currentY;
        }
        appendArc(currentX, currentY, rx, ry, rotation, largeArc, sweep, x, y);
        currentX = x;
        currentY = y;
        lastCommand = relative ? 'a' : 'A';
    }

    /** Approximates an elliptic arc with cubic Bezier segments of at most 90 degrees. */
    private void appendArc(double x1, double y1, double rx, double ry, double rotation,
            boolean largeArc, boolean sweep, double x2, double y2) {
        if (x1 == x2 && y1 == y2) {
            return;
        }
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        if (rx == 0 || ry == 0) {
            elements.add(new LineTo(x2, y2));
            return;
        }
        double phi = Math.toRadians(rotation % 360);
        double cosPhi = Math.cos(phi);
        double sinPhi = Math.sin(phi);
        double dx = (x1 - x2) / 2;
        double dy = (y1 - y2) / 2;
        double x1p = cosPhi * dx + sinPhi * dy;
        double y1p = -sinPhi * dx + cosPhi * dy;
        double lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (lambda > 1) {
            double scale = Math.sqrt(lambda);
            rx *= scale;
            ry *= scale;
        }
        double rx2 = rx * rx;
        double ry2 = ry * ry;
        double numerator = rx2 * ry2 - rx2 * y1p * y1p - ry2 * x1p * x1p;
        double denominator = rx2 * y1p * y1p + ry2 * x1p * x1p;
        double coefficient = 0;
        if (denominator > 0) {
            coefficient = Math.sqrt(Math.max(0, numerator / denominator));
        }
        if (largeArc == sweep) {
            coefficient = -coefficient;
        }
        double cxp = coefficient * rx * y1p / ry;
        double cyp = -coefficient * ry * x1p / rx;
        double cx = cosPhi * cxp - sinPhi * cyp + (x1 + x2) / 2;
        double cy = sinPhi * cxp + cosPhi * cyp + (y1 + y2) / 2;
        double startAngle = angle(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry);
        double delta = angle((x1p - cxp) / rx, (y1p - cyp) / ry,
            (-x1p - cxp) / rx, (-y1p - cyp) / ry) % (2 * Math.PI);
        if (!sweep && delta > 0) {
            delta -= 2 * Math.PI;
        } else if (sweep && delta < 0) {
            delta += 2 * Math.PI;
        }
        int segments = (int) Math.ceil(Math.abs(delta) / (Math.PI / 2));
        if (segments < 1) {
            segments = 1;
        }
        double step = delta / segments;
        double angle = startAngle;
        for (int i = 0; i < segments; i++) {
            double nextAngle = angle + step;
            double alpha = 4.0 / 3.0 * Math.tan(step / 4);
            double cosA = Math.cos(angle);
            double sinA = Math.sin(angle);
            double cosB = Math.cos(nextAngle);
            double sinB = Math.sin(nextAngle);
            double p1x = cx + cosPhi * rx * cosA - sinPhi * ry * sinA;
            double p1y = cy + sinPhi * rx * cosA + cosPhi * ry * sinA;
            double p2x = cx + cosPhi * rx * cosB - sinPhi * ry * sinB;
            double p2y = cy + sinPhi * rx * cosB + cosPhi * ry * sinB;
            double c1x = p1x - alpha * (cosPhi * rx * sinA + sinPhi * ry * cosA);
            double c1y = p1y - alpha * (sinPhi * rx * sinA - cosPhi * ry * cosA);
            double c2x = p2x + alpha * (cosPhi * rx * sinB + sinPhi * ry * cosB);
            double c2y = p2y + alpha * (sinPhi * rx * sinB - cosPhi * ry * cosB);
            elements.add(new CubicCurveTo(c1x, c1y, c2x, c2y, p2x, p2y));
            angle = nextAngle;
        }
    }

    private static double angle(double ux, double uy, double vx, double vy) {
        double dot = ux * vx + uy * vy;
        double length = Math.sqrt(ux * ux + uy * uy) * Math.sqrt(vx * vx + vy * vy);
        double value = 0;
        if (length > 0) {
            value = Math.acos(Math.max(-1, Math.min(1, dot / length)));
        }
        if (ux * vy - uy * vx < 0) {
            value = -value;
        }
        return value;
    }

    private boolean flag() {
        skipSeparators();
        if (index >= data.length()) {
            throw new IllegalArgumentException("Missing arc flag in SVG path");
        }
        char value = data.charAt(index);
        if (value != '0' && value != '1') {
            throw new IllegalArgumentException("Invalid arc flag in SVG path: " + value);
        }
        index++;
        return value == '1';
    }

    private double number() {
        skipSeparators();
        int start = index;
        consumeSign();
        consumeDigits();
        consumeFraction();
        consumeExponent();
        if (start == index) {
            throw new IllegalArgumentException("Expected a number in SVG path data");
        }
        return Double.parseDouble(data.substring(start, index));
    }

    private void consumeSign() {
        if (index < data.length() && (data.charAt(index) == '+' || data.charAt(index) == '-')) {
            index++;
        }
    }

    private void consumeDigits() {
        while (index < data.length() && isDigit(data.charAt(index))) {
            index++;
        }
    }

    private void consumeFraction() {
        if (index < data.length() && data.charAt(index) == '.') {
            index++;
            consumeDigits();
        }
    }

    private void consumeExponent() {
        if (index < data.length() && (data.charAt(index) == 'e' || data.charAt(index) == 'E')) {
            index++;
            consumeSign();
            consumeDigits();
        }
    }

    private void skipSeparators() {
        while (index < data.length()) {
            char value = data.charAt(index);
            if (value == ' ' || value == '\t' || value == '\n' || value == '\r' || value == ',') {
                index++;
            } else {
                return;
            }
        }
    }

    private static boolean isDigit(char value) {
        return value >= '0' && value <= '9';
    }

    private static boolean isCommand(char value) {
        return "MmLlHhVvCcSsQqTtAaZz".indexOf(value) >= 0;
    }
}
