package com.tetherolide.tool;

/** Receives process output incrementally while a command runs. */
public interface OutputSink {

    /**
     * Called from a drainer thread for each bounded chunk of output.
     * Implementations must return quickly: a slow sink blocks the pipe.
     */
    void onOutput(boolean standardError, String text);
}
