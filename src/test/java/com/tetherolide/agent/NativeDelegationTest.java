package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Integration tests for the native delegate_subagent tool path. */
public class NativeDelegationTest {

    @Test
    public void oneDelegationRunsAndRecordsParentChildRelationship() {
        ScriptedAdapter adapter = new ScriptedAdapter("parent task", "child work",
            "child result", ScriptedAdapter.ANSWER, null, null);
        AgentRun parent = makeParent("{}");
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(
            makeRequest(parent, adapter, new AgentBudget()), store, listener, new CacheMetrics());

        task.run();

        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
        Assertions.assertEquals(0, listener.errors.size());
        List<AgentRun> children = store.childrenOf(parent.getId());
        Assertions.assertEquals(1, children.size());
        Assertions.assertEquals(AgentState.COMPLETED, children.get(0).getState());
        Assertions.assertEquals(parent.getId(), children.get(0).getParentRunId());
        Assertions.assertTrue(store.hasEvent(parent.getId(), "delegation_submitted"));
        Assertions.assertTrue(store.hasEvent(parent.getId(), "delegation_aggregated"));
    }

    @Test
    public void depthLimitRejectsDelegation() {
        ScriptedAdapter adapter = new ScriptedAdapter("parent task", "child work",
            "child result", ScriptedAdapter.ANSWER, null, null);
        AgentRun parent = makeParent("{\"depth\":\"1\"}");
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(
            makeRequest(parent, adapter, new AgentBudget()), store, listener, new CacheMetrics());

        task.run();

        Assertions.assertEquals(AgentState.FAILED, listener.finalState);
        Assertions.assertTrue(listener.hasErrorContaining("depth"));
        Assertions.assertEquals(0, store.childrenOf(parent.getId()).size());
    }

    @Test
    public void parentCancellationCancelsChildren() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ScriptedAdapter adapter = new ScriptedAdapter("parent task", "blocking child",
            "child result", ScriptedAdapter.BLOCK, started, release);
        AgentRun parent = makeParent("{}");
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        final AgentExecutionTask task = new AgentExecutionTask(
            makeRequest(parent, adapter, new AgentBudget()), store, listener, new CacheMetrics());

        Thread runner = new Thread(task, "native-delegation-test");
        runner.setDaemon(true);
        runner.start();
        Assertions.assertTrue(started.await(5L, TimeUnit.SECONDS));
        task.cancel();
        release.countDown();
        runner.join(10000L);

        Assertions.assertFalse(runner.isAlive());
        List<AgentRun> children = store.childrenOf(parent.getId());
        Assertions.assertEquals(1, children.size());
        Assertions.assertEquals(AgentState.CANCELLED, children.get(0).getState());
        Assertions.assertEquals(AgentState.CANCELLED, listener.finalState);
    }

    @Test
    public void childFailurePropagatesToParent() {
        ScriptedAdapter adapter = new ScriptedAdapter("parent task", "failing child",
            "child exploded", ScriptedAdapter.FAIL, null, null);
        AgentRun parent = makeParent("{}");
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(
            makeRequest(parent, adapter, new AgentBudget()), store, listener, new CacheMetrics());

        task.run();

        Assertions.assertEquals(AgentState.FAILED, listener.finalState);
        Assertions.assertTrue(listener.hasErrorContaining("child exploded"));
        List<AgentRun> children = store.childrenOf(parent.getId());
        Assertions.assertEquals(1, children.size());
        Assertions.assertEquals(AgentState.FAILED, children.get(0).getState());
    }

    private AgentRun makeParent(String metadata) {
        AgentRun run = new AgentRun();
        run.setTask("parent task");
        run.setMetadataJson(metadata);
        run.setState(AgentState.CREATED);
        return run;
    }

    private AgentRequest makeRequest(AgentRun parent, ProviderAdapter adapter, AgentBudget budget) {
        AgentRequest request = new AgentRequest();
        request.setTask("parent task");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("local-test");
        request.setAccount(account);
        request.setModelId("test-model");
        request.setAdapter(adapter);
        request.setTools(new SimpleToolRegistry());
        request.setPermissions(new DefaultPermissionEngine());
        request.setApprovals(new AutoApprove());
        request.setBudget(budget);
        request.setResumeRun(parent);
        return request;
    }

    private static class AutoApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static class RecordingListener implements AgentListener {

        private final ArrayList<String> errors = new ArrayList<String>();
        private volatile AgentState finalState;

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
            finalState = run.getState();
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            finalState = run.getState();
        }

        public void onError(String message) {
            errors.add(message);
        }

        boolean hasErrorContaining(String text) {
            for (int index = 0; index < errors.size(); index++) {
                if (errors.get(index).contains(text)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static class MemoryStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();
        private final Map<UUID, ArrayList<AgentEvent>> events =
            new HashMap<UUID, ArrayList<AgentEvent>>();

        public synchronized void saveRun(AgentRun run) {
            runs.put(run.getId(), run);
        }

        public synchronized AgentRun loadRun(UUID runId) {
            return runs.get(runId);
        }

        public synchronized List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>(runs.values());
        }

        public synchronized void appendEvent(AgentEvent event) {
            ArrayList<AgentEvent> list = events.get(event.getRunId());
            if (list == null) {
                list = new ArrayList<AgentEvent>();
                events.put(event.getRunId(), list);
            }
            list.add(event);
        }

        public synchronized List<AgentEvent> loadEvents(UUID runId) {
            ArrayList<AgentEvent> list = events.get(runId);
            if (list == null) {
                return new ArrayList<AgentEvent>();
            }
            return new ArrayList<AgentEvent>(list);
        }

        public void saveCheckpoint(Checkpoint checkpoint) {
        }

        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return null;
        }

        synchronized List<AgentRun> childrenOf(UUID parentId) {
            ArrayList<AgentRun> result = new ArrayList<AgentRun>();
            Iterator<AgentRun> iterator = runs.values().iterator();
            while (iterator.hasNext()) {
                AgentRun run = iterator.next();
                if (parentId.equals(run.getParentRunId())) {
                    result.add(run);
                }
            }
            return result;
        }

        synchronized boolean hasEvent(UUID runId, String type) {
            ArrayList<AgentEvent> list = events.get(runId);
            if (list == null) {
                return false;
            }
            for (int index = 0; index < list.size(); index++) {
                if (type.equals(list.get(index).getEventType())) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Emits one delegation for the parent task, then scripted child or final behavior. */
    private static class ScriptedAdapter implements ProviderAdapter {

        static final String ANSWER = "answer";
        static final String FAIL = "fail";
        static final String BLOCK = "block";

        private final String parentTask;
        private final String childTask;
        private final String childOutput;
        private final String childMode;
        private final CountDownLatch started;
        private final CountDownLatch release;
        private volatile boolean delegateEmitted;

        ScriptedAdapter(String parentTaskValue, String childTaskValue, String childOutputValue,
                        String childModeValue, CountDownLatch startedValue,
                        CountDownLatch releaseValue) {
            this.parentTask = parentTaskValue;
            this.childTask = childTaskValue;
            this.childOutput = childOutputValue;
            this.childMode = childModeValue;
            this.started = startedValue;
            this.release = releaseValue;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("local-test");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                               String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            String task = request.getMessages().get(0).getContent();
            if (parentTask.equals(task) && !delegateEmitted) {
                delegateEmitted = true;
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson("{\"name\":\"delegate_subagent\",\"arguments\":"
                    + "\"{\\\"task\\\":\\\"" + childTask + "\\\"}\"}");
                listener.onChunk(call);
            } else if (childTask.equals(task)) {
                emitChild(listener);
            } else {
                InferenceChunk text = new InferenceChunk();
                text.setType(InferenceChunk.DELTA);
                text.setText("parent finished");
                listener.onChunk(text);
            }
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
            return new ImmediateHandle();
        }

        private void emitChild(StreamListener listener) {
            if (BLOCK.equals(childMode)) {
                started.countDown();
                awaitRelease();
            }
            InferenceChunk chunk = new InferenceChunk();
            if (FAIL.equals(childMode)) {
                chunk.setType(InferenceChunk.ERROR);
                chunk.setText(childOutput);
            } else {
                chunk.setType(InferenceChunk.DELTA);
                chunk.setText(childOutput);
            }
            listener.onChunk(chunk);
        }

        private void awaitRelease() {
            try {
                release.await(5L, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static class ImmediateHandle implements InferenceHandle {

        private boolean cancelled;

        public void cancel() {
            cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isDone() {
            return true;
        }
    }
}
