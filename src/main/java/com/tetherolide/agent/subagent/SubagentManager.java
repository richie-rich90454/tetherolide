package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentExecutionTask;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Ids;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded native subagent delegation with cancellation and failure-safe aggregation. */
public class SubagentManager {

    public static final int MAX_DEPTH = 2;
    public static final int MAX_CONCURRENT = 4;
    public static final int QUEUE_CAPACITY = 16;

    private final Object lock = new Object();
    private final AgentStore store;
    private final CacheMetrics metrics;
    private final AgentBudget inheritedBudget;
    private final ThreadPoolExecutor executor;
    private final ConcurrentHashMap<String, ChildHandle> pending =
        new ConcurrentHashMap<String, ChildHandle>();
    private final ArrayList<ChildHandle> submissions = new ArrayList<ChildHandle>();

    public SubagentManager(AgentStore storeValue, CacheMetrics metricsValue) {
        this(storeValue, metricsValue, new AgentBudget());
    }

    public SubagentManager(AgentStore storeValue, CacheMetrics metricsValue,
                           AgentBudget inheritedBudgetValue) {
        this.store = storeValue;
        this.metrics = metricsValue;
        this.inheritedBudget = inheritedBudgetValue == null ? new AgentBudget() : inheritedBudgetValue;
        this.executor = new ThreadPoolExecutor(MAX_CONCURRENT, MAX_CONCURRENT, 60L,
            TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(QUEUE_CAPACITY),
            new SubagentThreadFactory());
    }

    public UUID submit(SubagentRequest request, SubagentListener listener) {
        if (request == null) {
            reject(listener, "A subagent request is required");
            return null; // why: an invalid request is rejected before running
        }
        if (request.getDepth() >= MAX_DEPTH) {
            reject(listener, "Maximum subagent depth of " + MAX_DEPTH + " exceeded");
            return null; // why: the depth limit rejects the request
        }
        AgentRun run = createRun(request);
        ChildHandle handle = new ChildHandle(run, request, listener);
        ChildAgentListener childListener = new ChildAgentListener(handle, this);
        AgentExecutionTask task = new AgentExecutionTask(buildAgentRequest(request, run),
            store, childListener, metrics);
        handle.setTask(task);
        SubagentRunWrapper wrapper = new SubagentRunWrapper(task, this, run.getId());
        handle.setWrapper(wrapper);
        synchronized (lock) {
            submissions.add(handle);
        }
        pending.put(run.getId().toString(), handle);
        try {
            executor.execute(wrapper);
        } catch (RejectedExecutionException error) {
            complete(handle, failureResult(handle, "Subagent queue is full"));
            return null; // why: the queue rejected the run after it was reported
        }
        return run.getId();
    }

    public void cancel(UUID runId) {
        if (runId == null) {
            return;
        }
        ChildHandle handle = pending.get(runId.toString());
        if (handle == null) {
            return;
        }
        AgentExecutionTask task = handle.getTask();
        if (task != null) {
            task.cancel();
        }
        SubagentRunWrapper wrapper = handle.getWrapper();
        if (wrapper != null && executor.remove(wrapper)) {
            AgentRun run = handle.getRun();
            if (run != null) {
                run.setState(AgentState.CANCELLED);
                run.setUpdatedAt(System.currentTimeMillis());
                store.saveRun(run);
            }
            complete(handle, cancelledResult(handle));
        }
    }

    public void cancelAll() {
        List<ChildHandle> snapshot = new ArrayList<ChildHandle>(pending.values());
        for (int index = 0; index < snapshot.size(); index++) {
            AgentRun run = snapshot.get(index).getRun();
            if (run != null) {
                cancel(run.getId());
            }
        }
    }

    public boolean waitForIdle(long seconds) {
        long deadline = System.currentTimeMillis() + Math.max(0L, seconds) * 1000L;
        synchronized (lock) {
            while (!pending.isEmpty()) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    return false;
                }
                try {
                    lock.wait(remaining);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    public List<SubagentResult> results() {
        ArrayList<SubagentResult> copy = new ArrayList<SubagentResult>();
        synchronized (lock) {
            for (int index = 0; index < submissions.size(); index++) {
                SubagentResult result = submissions.get(index).getResult();
                if (result != null) {
                    copy.add(result);
                }
            }
        }
        return copy;
    }

    /** One aggregate result; any failure or cancellation is propagated to the parent. */
    public SubagentResult aggregate(UUID parentRunId, String task) {
        StringBuilder output = new StringBuilder();
        boolean failed = false;
        boolean cancelled = false;
        String firstError = null;
        UUID checkpointId = null;
        synchronized (lock) {
            for (int index = 0; index < submissions.size(); index++) {
                SubagentResult child = submissions.get(index).getResult();
                if (child == null) {
                    continue;
                }
                if (output.length() > 0) {
                    output.append('\n');
                }
                if (child.getOutput() != null) {
                    output.append(child.getOutput());
                }
                if (child.getState() == AgentState.FAILED) {
                    failed = true;
                    if (firstError == null) {
                        firstError = child.getError();
                    }
                }
                if (child.getState() == AgentState.CANCELLED) {
                    cancelled = true;
                }
                if (child.getCheckpointId() != null) {
                    checkpointId = child.getCheckpointId();
                }
            }
        }
        SubagentResult result = new SubagentResult();
        result.setChildRunId(parentRunId);
        result.setTask(task);
        result.setOutput(output.toString());
        result.setCheckpointId(checkpointId);
        if (failed) {
            result.setState(AgentState.FAILED);
            result.setError(firstError == null ? "A child agent failed" : firstError);
        } else if (cancelled) {
            result.setState(AgentState.CANCELLED);
        } else {
            result.setState(AgentState.COMPLETED);
        }
        return result;
    }

    public int runningCount() {
        return executor.getActiveCount();
    }

    public int queuedCount() {
        return executor.getQueue().size();
    }

    public void shutdown() {
        cancelAll();
        executor.shutdown();
    }

    void complete(ChildHandle handle, SubagentResult result) {
        if (!handle.finish()) {
            return;
        }
        handle.setResult(result);
        AgentRun run = handle.getRun();
        if (result.getState() == AgentState.FAILED && run != null && !isTerminal(run.getState())) {
            run.setState(AgentState.FAILED);
            run.setUpdatedAt(System.currentTimeMillis());
            store.saveRun(run);
        }
        synchronized (lock) {
            if (run != null) {
                pending.remove(run.getId().toString());
            }
            lock.notifyAll();
        }
        SubagentListener listener = handle.getListener();
        if (listener != null) {
            listener.onComplete(result);
        }
        // why: keep the small result for aggregation but drop the runner graph it no longer needs.
        handle.release();
    }

    void onRunFinished(UUID runId) {
        ChildHandle handle = pending.get(runId.toString());
        if (handle != null) {
            complete(handle, failureResult(handle, "Subagent ended without a result"));
        }
    }

    private AgentRun createRun(SubagentRequest request) {
        AgentRun run = new AgentRun();
        run.setParentRunId(request.getParentRunId());
        run.setWorkspace(request.getWorkspace());
        run.setProviderAccountId(request.getAccount() == null ? null : request.getAccount().getId());
        run.setModelId(request.getModelId());
        run.setHarnessId("native");
        run.setTask(request.getTask());
        run.setState(AgentState.CREATED);
        // Depth travels in metadata so a child can bound its own descendants.
        run.setMetadataJson("{\"depth\":\"" + request.getDepth() + "\"}");
        store.saveRun(run);
        return run;
    }

    private AgentRequest buildAgentRequest(SubagentRequest request, AgentRun run) {
        AgentRequest child = new AgentRequest();
        child.setTask(request.getTask());
        child.setWorkspace(request.getWorkspace());
        child.setAccount(request.getAccount());
        child.setModelId(request.getModelId());
        child.setAdapter(request.getAdapter());
        child.setTools(request.getTools());
        UUID parentRunId = request.getParentRunId();
        String parentAgentId = parentRunId == null ? "" : Ids.text(parentRunId);
        child.setPermissions(new ScopedPermissionEngine(request.getPermissions(), parentAgentId));
        child.setApprovals(request.getApprovals());
        child.setBudget(clampBudget(request.getBudget()));
        child.setResumeRun(run);
        return child;
    }

    private AgentBudget clampBudget(AgentBudget source) {
        AgentBudget result = new AgentBudget();
        AgentBudget base = source == null ? inheritedBudget : source;
        result.setMaxIterations(Math.min(base.getMaxIterations(), inheritedBudget.getMaxIterations()));
        result.setTimeoutSeconds(Math.min(base.getTimeoutSeconds(), inheritedBudget.getTimeoutSeconds()));
        result.setMaxOutputTokens(Math.min(base.getMaxOutputTokens(), inheritedBudget.getMaxOutputTokens()));
        result.setMaxToolCalls(Math.min(base.getMaxToolCalls(), inheritedBudget.getMaxToolCalls()));
        return result;
    }

    private SubagentResult failureResult(ChildHandle handle, String message) {
        SubagentResult result = new SubagentResult();
        result.setChildRunId(handle.getRun() == null ? null : handle.getRun().getId());
        result.setTask(handle.getRequest() == null ? "" : handle.getRequest().getTask());
        result.setOutput("");
        result.setState(AgentState.FAILED);
        result.setError(message);
        return result;
    }

    private SubagentResult cancelledResult(ChildHandle handle) {
        SubagentResult result = failureResult(handle, null);
        result.setState(AgentState.CANCELLED);
        if (handle.getRun() != null) {
            result.setCheckpointId(handle.getRun().getCheckpointId());
        }
        return result;
    }

    private void reject(SubagentListener listener, String message) {
        ChildHandle handle = new ChildHandle(null, null, listener);
        synchronized (lock) {
            submissions.add(handle);
        }
        complete(handle, failureResult(handle, message));
    }

    private boolean isTerminal(AgentState state) {
        return state == AgentState.COMPLETED || state == AgentState.FAILED
            || state == AgentState.CANCELLED;
    }
}
