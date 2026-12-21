package com.tetherolide.ui.interaction;

import java.util.concurrent.CountDownLatch;

/** Runs an action on the FX thread and records any failure. */
final class FxCall implements Runnable {

    private final Runnable action;
    private final CountDownLatch latch;
    private final Throwable[] failure;

    FxCall(Runnable value, CountDownLatch latchValue, Throwable[] failureValue) {
        this.action = value;
        this.latch = latchValue;
        this.failure = failureValue;
    }

    public void run() {
        try {
            action.run();
        } catch (Throwable error) {
            failure[0] = error;
        } finally {
            latch.countDown();
        }
    }
}
