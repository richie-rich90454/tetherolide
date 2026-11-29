package com.tetherolide.ui.markdown;

/** Bounds the JavaFX nodes created by a single render call. */
final class NodeBudget {

    private final int limit;
    private int used;

    NodeBudget(int limitValue) {
        this.limit = limitValue;
        this.used = 0;
    }

    boolean take() {
        // One slot stays free so the truncation marker can always be emitted.
        if (used >= limit - 1) {
            return false;
        }
        used++;
        return true;
    }

    boolean takeMarker() {
        if (used >= limit) {
            return false;
        }
        used++;
        return true;
    }

    boolean isExhausted() {
        return used >= limit - 1;
    }
}
