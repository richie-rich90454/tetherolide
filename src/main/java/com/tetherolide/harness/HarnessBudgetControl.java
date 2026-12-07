package com.tetherolide.harness;

/** Reports a budget overrun to the listener and cancels the session through the adapter. */
public final class HarnessBudgetControl implements HarnessSessionControl {

    private final HarnessAdapter adapter;
    private final HarnessListener listener;

    public HarnessBudgetControl(HarnessAdapter adapterValue, HarnessListener listenerValue) {
        this.adapter = adapterValue;
        this.listener = listenerValue;
    }

    public void cancelSession(String sessionId) throws Exception {
        adapter.cancel(sessionId);
    }

    public void reportBudgetExceeded(String sessionId, HarnessResourceUsage usage) {
        String detail = usage == null ? sessionId : usage.describe();
        listener.onError("Harness session exceeded its resource budget: " + detail);
    }
}
