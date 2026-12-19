package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.storage.AgentRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded scheduler for native and delegated agent runs. */
public class AgentCoordinator {

    private static final int MAX_CONCURRENT = 4;
    private static final int QUEUE_CAPACITY = 32;

    private final AgentStore store;
    private final CacheMetrics metrics;
    private final ThreadPoolExecutor executor;
    private final ConcurrentHashMap<String, AgentExecutionTask> active =
        new ConcurrentHashMap<String, AgentExecutionTask>();

    public AgentCoordinator(AgentStore storeValue, CacheMetrics metricsValue) {
        this.store = storeValue;
        this.metrics = metricsValue;
        this.executor = new ThreadPoolExecutor(2, MAX_CONCURRENT, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(QUEUE_CAPACITY), new AgentThreadFactory());
    }

    public UUID submit(AgentRequest request, AgentListener listener) {
        AgentRun run = new AgentRun();
        run.setParentRunId(request.getParentRunId());
        run.setWorkspace(request.getWorkspace());
        run.setProviderAccountId(request.getAccount() == null ? null
            : request.getAccount().getId());
        run.setModelId(request.getModelId());
        run.setHarnessId("native");
        run.setTask(request.getTask());
        run.setState(AgentState.CREATED);
        store.saveRun(run);
        if (active.size() >= MAX_CONCURRENT) {
            listener.onError("Too many active agent runs; maximum is " + MAX_CONCURRENT);
            return run.getId();
        }
        // The task owns the run created above; it must never create a second one.
        AgentExecutionTask task = new AgentExecutionTask(request, store, listener, metrics, run);
        active.put(run.getId().toString(), task);
        try {
            executor.execute(new AgentRunWrapper(task, run.getId(), active));
        } catch (RejectedExecutionException error) {
            active.remove(run.getId().toString());
            listener.onError("Agent queue is full; the run was not started");
        }
        return run.getId();
    }

    public void resume(UUID runId, AgentRequest request, AgentListener listener) {
        AgentRun run = store.loadRun(runId);
        if (run == null) {
            listener.onError("Unknown run: " + runId);
            return;
        }
        request.setResumeRun(run);
        AgentExecutionTask task = new AgentExecutionTask(request, store, listener, metrics);
        active.put(runId.toString(), task);
        executor.execute(new AgentRunWrapper(task, runId, active));
    }

    public void cancel(UUID runId) {
        AgentExecutionTask task = active.get(runId.toString());
        if (task != null) {
            task.cancel();
        }
    }

    public int activeCount() {
        return active.size();
    }

    public List<AgentRun> recentRuns(int limit) {
        ArrayList<AgentRun> result = new ArrayList<AgentRun>();
        if (limit <= 0) {
            return result;
        }
        List<AgentRun> runs;
        if (store instanceof AgentRepository) {
            // The JDBC store applies the limit in SQL instead of materializing every run.
            runs = ((AgentRepository) store).loadResumableRuns(limit);
        } else {
            runs = store.loadResumableRuns();
        }
        int count = Math.min(limit, runs.size());
        for (int index = 0; index < count; index++) {
            result.add(runs.get(index));
        }
        return result;
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    /** Named callback for reporting startup recovery decisions. */
    public interface RecoveryHandler {

        void onRecovered(AgentRun run, Checkpoint checkpoint);

        void onSkipped(AgentRun run, String reason);
    }

    /** Marks interrupted runs and reports them; never executes a run. */
    public void recoverInterruptedRuns(RecoveryHandler handler) {
        if (handler == null) {
            return;
        }
        List<AgentRun> runs = store.loadResumableRuns();
        for (int index = 0; index < runs.size(); index++) {
            AgentRun run = runs.get(index);
            if (!isInterrupted(run.getState())) {
                continue;
            }
            Checkpoint checkpoint = store.loadLatestCheckpoint(run.getId());
            String reason = uncertainReason(checkpoint);
            if (reason == null) {
                pauseForRecovery(run, checkpoint);
                handler.onRecovered(run, checkpoint);
            } else {
                cancelForRecovery(run, checkpoint, reason);
                handler.onSkipped(run, reason);
            }
        }
    }

    private boolean isInterrupted(AgentState state) {
        return state == AgentState.EXECUTING || state == AgentState.WAITING_FOR_MODEL
            || state == AgentState.WAITING_FOR_APPROVAL || state == AgentState.PLANNING
            || state == AgentState.PAUSED;
    }

    private String uncertainReason(Checkpoint checkpoint) {
        if (checkpoint == null) {
            return null; // why: no checkpoint means nothing is uncertain
        }
        String stateJson = checkpoint.getStateJson();
        if (stateJson == null) {
            stateJson = "";
        }
        String staging = AgentJson.field(stateJson, "staging");
        if (!"tool".equals(staging)) {
            return null; // why: only tool-stage runs are resumed here
        }
        // A staged tool batch may have run; startup cannot confirm its outcome.
        return "Interrupted after staging non-idempotent tool work at checkpoint "
            + checkpoint.getSequence() + " (idempotency key "
            + checkpoint.getIdempotencyKey() + ")";
    }

    private void pauseForRecovery(AgentRun run, Checkpoint checkpoint) {
        if (run.getState() != AgentState.PAUSED) {
            run.setState(AgentState.PAUSED);
            run.setUpdatedAt(System.currentTimeMillis());
            store.saveRun(run);
        }
        appendRecoveryEvent(run, "recovery_notice", checkpoint, "");
    }

    private void cancelForRecovery(AgentRun run, Checkpoint checkpoint, String reason) {
        run.setState(AgentState.CANCELLED);
        run.setUpdatedAt(System.currentTimeMillis());
        store.saveRun(run);
        appendRecoveryEvent(run, "recovery_skipped", checkpoint, reason);
    }

    private void appendRecoveryEvent(AgentRun run, String type, Checkpoint checkpoint,
                                     String reason) {
        long sequence = checkpoint == null ? 0L : checkpoint.getSequence();
        AgentEvent event = new AgentEvent();
        event.setRunId(run.getId());
        event.setEventType(type);
        StringBuilder payload = new StringBuilder("{\"run\":");
        payload.append(quote(run.getId().toString()));
        payload.append(",\"checkpoint\":").append(sequence);
        if (reason.length() > 0) {
            payload.append(",\"reason\":").append(quote(reason));
        }
        event.setPayloadJson(payload.append('}').toString());
        store.appendEvent(event);
    }

    private static String quote(String value) {
        StringBuilder text = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                text.append('\\').append(current);
            } else {
                text.append(current);
            }
        }
        return text.append('"').toString();
    }
}
