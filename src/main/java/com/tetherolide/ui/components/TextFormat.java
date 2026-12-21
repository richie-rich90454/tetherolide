package com.tetherolide.ui.components;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Locale-aware display formatting shared by the UI: dates and times in the
 * user's zone and order, percentages with the user's decimal separator,
 * English plural labels, and truncation that never splits a surrogate pair.
 *
 * <p>Exports must not use these helpers: machine-readable files stay in
 * {@link Locale#ROOT} with a fixed layout.</p>
 */
public final class TextFormat {

    private static final String ELLIPSIS = "...";

    private TextFormat() {
    }

    /** Medium date and short time for a stored millisecond value. */
    public static String dateTime(long epochMillis) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(new Date(epochMillis));
    }

    /** Medium date without a time for a stored millisecond value. */
    public static String date(long epochMillis) {
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(epochMillis));
    }

    /** Short time of day for a stored millisecond value. */
    public static String time(long epochMillis) {
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(epochMillis));
    }

    /** One-decimal percent of a 0..1 ratio, clamped so bad input stays honest. */
    public static String percent(double ratio) {
        double bounded = ratio;
        if (Double.isNaN(bounded) || bounded < 0.0) {
            bounded = 0.0;
        }
        if (bounded > 1.0) {
            bounded = 1.0;
        }
        NumberFormat format = NumberFormat.getPercentInstance(Locale.getDefault());
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(1);
        return format.format(bounded);
    }

    /** "1 request", "2 requests": the count followed by the matching English noun. */
    public static String plural(long count, String singular, String pluralForm) {
        return count + " " + (count == 1L ? singular : pluralForm);
    }

    /**
     * Shortens to at most {@code maxCodePoints} code points plus an ellipsis.
     * Counting code points keeps an emoji or a CJK character whole.
     */
    public static String truncate(String text, int maxCodePoints) {
        if (text == null) {
            return "";
        }
        if (maxCodePoints <= 0) {
            return "";
        }
        if (text.codePointCount(0, text.length()) <= maxCodePoints) {
            return text;
        }
        int end = text.offsetByCodePoints(0, maxCodePoints);
        return text.substring(0, end) + ELLIPSIS;
    }
}
