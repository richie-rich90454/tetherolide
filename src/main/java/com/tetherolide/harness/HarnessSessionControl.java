package com.tetherolide.harness;

/** Callback used by the resource monitor when a session runs past its budget. */
public interface HarnessSessionControl {

    /** Stops the session. Runs off the JavaFX thread, on the monitor's watchdog. */
    void cancelSession(String sessionId) throws Exception;

    /** Reports the exceeded budget to the harness listener. */
    void reportBudgetExceeded(String sessionId, HarnessResourceUsage usage);
}
