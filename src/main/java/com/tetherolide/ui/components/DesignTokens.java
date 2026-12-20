package com.tetherolide.ui.components;

/**
 * Shared geometry and type scale for the TetherOlide design system.
 *
 * <p>JavaFX CSS cannot store size values in variables, so the canonical
 * numbers live here and are mirrored by the documented rules in app.css. Views
 * should pull spacing, heights and icon sizes from these constants instead of
 * inventing local values.</p>
 */
public final class DesignTokens {

    private DesignTokens() {
    }

    /* Spacing scale (4pt grid). */
    public static final int SPACE_1 = 4;
    public static final int SPACE_2 = 8;
    public static final int SPACE_3 = 12;
    public static final int SPACE_4 = 16;
    public static final int SPACE_6 = 24;
    public static final int SPACE_8 = 32;

    /* Corner radii: structural surfaces stay nearly square. */
    public static final int RADIUS_SMALL = 3;
    public static final int RADIUS_STANDARD = 4;
    public static final int RADIUS_CARD = 6;
    public static final int RADIUS_DIALOG = 8;

    /* Control heights. */
    public static final int CONTROL_COMPACT = 28;
    public static final int CONTROL_STANDARD = 32;
    public static final int CONTROL_LARGE = 36;
    public static final int TABLE_ROW = 34;
    public static final int NAV_ROW = 32;

    /* Icon sizes. */
    public static final int ICON_SMALL = 14;
    public static final int ICON_MEDIUM = 16;
    public static final int ICON_LARGE = 20;

    /* Typography roles. */
    public static final int FONT_WORKSPACE_TITLE = 22;
    public static final int FONT_SECTION_HEADING = 14;
    public static final int FONT_BODY = 13;
    public static final int FONT_TABLE = 12;
    public static final int FONT_MENU = 12;
    public static final int FONT_METADATA = 11;

    /* Structural widths. */
    public static final int TOP_BAR_HEIGHT = 44;
    public static final int TABLE_HEADER_HEIGHT = 30;
    public static final int SCROLLBAR_THICKNESS = 12;
    public static final int CONTENT_MAX_WIDTH = 1480;
}
