package com.tetherolide.agent.subagent;

import com.tetherolide.domain.AgentState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Named listener that counts completions and keeps progress states. */
class RecordingSubagentListener implements SubagentListener {

    private final ArrayList<SubagentResult> completed = new ArrayList<SubagentResult>();
    private final ArrayList<AgentState> progress = new ArrayList<AgentState>();
    private final CountDownLatch done;

    RecordingSubagentListener(int expectedCompletions) {
        this.done = new CountDownLatch(expectedCompletions);
    }

    public synchronized void onProgress(UUID childRunId, AgentState state) {
        progress.add(state);
    }

    public synchronized void onComplete(SubagentResult result) {
        completed.add(result);
        done.countDown();
    }

    boolean awaitDone(int seconds) throws InterruptedException {
        return done.await(seconds, TimeUnit.SECONDS);
    }

    synchronized List<SubagentResult> completed() {
        return new ArrayList<SubagentResult>(completed);
    }

    synchronized int progressCount() {
        return progress.size();
    }
}
