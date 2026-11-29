package com.tetherolide.live;

import com.tetherolide.domain.TokenUsage;

/** Formats live-provider outcomes from labels and counters only. */
public final class LiveResults {

    private LiveResults() {
    }

    public static String format(String label, boolean passed, long latencyMillis) {
        String outcome = "FAIL";
        if (passed) {
            outcome = "PASS";
        }
        return "[live] " + label + ": " + outcome + " (" + latencyMillis + " ms)";
    }

    public static void record(String label, boolean passed, long latencyMillis) {
        System.out.println(format(label, passed, latencyMillis));
    }

    public static void recordUsage(String label, TokenUsage usage) {
        if (usage == null) {
            System.out.println("[live] " + label + " usage: not reported");
            return;
        }
        System.out.println("[live] " + label + " usage: prompt=" + usage.getPromptTokens()
                + " completion=" + usage.getCompletionTokens()
                + " cached=" + usage.getCachedTokens());
    }
}
