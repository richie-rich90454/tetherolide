package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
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
        AgentExecutionTask task = new AgentExecutionTask(request, store, listener, metrics);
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
        active.put(run.getId().toString(), task);
        executor.execute(new AgentRunWrapper(task, run.getId(), active));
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
        List<AgentRun> runs = store.loadResumableRuns();
        ArrayList<AgentRun> result = new ArrayList<AgentRun>();
        int count = Math.min(limit, runs.size());
        for (int index = 0; index < count; index++) {
            result.add(runs.get(index));
        }
        return result;
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
