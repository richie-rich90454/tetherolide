package com.tetherolide.ui.interaction;

/** Evaluates one condition on the FX thread and publishes the result. */
final class CheckCondition implements Runnable {

    private final FxCondition condition;
    private final boolean[] result;

    CheckCondition(FxCondition value, boolean[] resultValue) {
        this.condition = value;
        this.result = resultValue;
    }

    public void run() {
        result[0] = condition.holds();
    }
}
