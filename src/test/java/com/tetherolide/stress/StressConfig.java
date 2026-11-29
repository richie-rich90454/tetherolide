package com.tetherolide.stress;

/** Reads stress workload sizes from system properties with fixed defaults. */
public final class StressConfig {

    public static final String MESSAGES_PROPERTY = "tetherolide.stress.messages";
    public static final String STREAMS_PROPERTY = "tetherolide.stress.streams";
    public static final String ITERATIONS_PROPERTY = "tetherolide.stress.iterations";

    public static final int DEFAULT_MESSAGES = 2000;
    public static final int DEFAULT_STREAMS = 4;
    public static final int DEFAULT_ITERATIONS = 20;

    private StressConfig() {
    }

    public static int messages() {
        return positiveInt(MESSAGES_PROPERTY, DEFAULT_MESSAGES);
    }

    public static int streams() {
        return positiveInt(STREAMS_PROPERTY, DEFAULT_STREAMS);
    }

    public static int iterations() {
        return positiveInt(ITERATIONS_PROPERTY, DEFAULT_ITERATIONS);
    }

    private static int positiveInt(String property, int fallback) {
        String raw = System.getProperty(property);
        if (raw == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException ignored) {
            // Invalid input keeps the documented default workload.
        }
        return fallback;
    }
}
