package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.failure.FakeAdapterBase;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** A delegated batch is checkpointed and a restart never replays its children. */
public final class DelegationCheckpointTest {

    @Test
    public void resumeRebuildsDelegationFromCheckpointWithoutReplayingChildren() {
        MemoryStore store = new MemoryStore();
        AgentRun parent = new AgentRun();
        parent.setTask("parent task");
        parent.setState(AgentState.CREATED);
        store.saveRun(parent);

        AgentExecutionTask task = new AgentExecutionTask(
            request(parent, new DelegatingAdapter("parent task", "child work")),
            store, new SilentListener(), new CacheMetrics());
        task.run();

        Assertions.assertEquals(AgentState.COMPLETED, parent.getState());
        Assertions.assertEquals(1, store.childrenOf(parent.getId()).size());
        Checkpoint latest = store.loadLatestCheckpoint(parent.getId());
        Assertions.assertNotNull(latest);
        String summaryJson = AgentJson.field(latest.getStateJson(),
            DelegationSummary.CHECKPOINT_KEY);
        Assertions.assertTrue(summaryJson.length() > 0,
            "delegation summary was not checkpointed: " + latest.getStateJson()
                + " history=" + store.historyText());
        DelegationSummary summary = DelegationSummary.fromJson(summaryJson);
        Assertions.assertEquals(AgentState.COMPLETED, summary.getAggregateState());
        Assertions.assertEquals(1, summary.childCount());
        Assertions.assertEquals(parent.getId(), summary.getParentRunId());
        Assertions.assertEquals(64, summary.getAggregateHash().length());

        parent.setState(AgentState.PAUSED);
        store.saveRun(parent);
        AgentExecutionTask resumed = new AgentExecutionTask(
            request(parent, new DelegatingAdapter("parent task", "child work")),
            store, new SilentListener(), new CacheMetrics());
        resumed.run();

        Assertions.assertEquals(AgentState.COMPLETED, parent.getState());
        Assertions.assertEquals(1, store.childrenOf(parent.getId()).size(),
            "a resume replayed an already delegated child");
        Assertions.assertTrue(store.countEvents(parent.getId(), "delegation_recovered") >= 1,
            "the resumed run must rebuild the delegation from its checkpoint");
        Assertions.assertEquals(1, store.countEvents(parent.getId(), "delegation_submitted"),
            "the resumed run must not submit the child again");
    }

    private static AgentRequest request(AgentRun run, DelegatingAdapter adapter) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("delegation-checkpoint-fake");
        AgentRequest request = new AgentRequest();
        request.setTask("parent task");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("delegation-checkpoint-model");
        request.setAdapter(adapter);
        request.setTools(new SimpleToolRegistry());
        request.setPermissions(new DefaultPermissionEngine());
        request.setApprovals(new AutoApprove());
        request.setBudget(new AgentBudget());
        request.setResumeRun(run);
        return request;
    }

    private static final class AutoApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static final class SilentListener implements AgentListener {

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
        }

        public void onError(String message) {
            Assertions.fail(message);
        }
    }

    /**
     * Delegates once for the parent task, answers for the child task, then answers
     * for the parent. A fresh instance is used per execution to force a repeat
     * delegation call on resume.
     */
    private static final class DelegatingAdapter extends FakeAdapterBase {

        private final String parentTask;
        private final String childTask;
        private boolean delegateEmitted;

        DelegatingAdapter(String parentTaskValue, String childTaskValue) {
            this.parentTask = parentTaskValue;
            this.childTask = childTaskValue;
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            String task = request.getMessages().get(0).getContent();
            if (this.parentTask.equals(task) && !this.delegateEmitted) {
                this.delegateEmitted = true;
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson("{\"name\":\"delegate_subagent\",\"arguments\":"
                    + "\"{\\\"task\\\":\\\"" + this.childTask + "\\\"}\"}");
                listener.onChunk(call);
            } else if (this.childTask.equals(task)) {
                InferenceChunk child = new InferenceChunk();
                child.setType(InferenceChunk.DELTA);
                child.setText("child result");
                listener.onChunk(child);
            } else {
                InferenceChunk answer = new InferenceChunk();
                answer.setType(InferenceChunk.DELTA);
                answer.setText("parent finished");
                listener.onChunk(answer);
            }
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
            return new ImmediateHandle();
        }
    }

    private static final class ImmediateHandle implements InferenceHandle {

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static final class MemoryStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();
        private final Map<UUID, ArrayList<AgentEvent>> events =
            new HashMap<UUID, ArrayList<AgentEvent>>();
        private final Map<UUID, Checkpoint> checkpoints = new HashMap<UUID, Checkpoint>();
        private final ArrayList<Checkpoint> history = new ArrayList<Checkpoint>();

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

        public synchronized void saveCheckpoint(Checkpoint checkpoint) {
            checkpoints.put(checkpoint.getRunId(), checkpoint);
            history.add(checkpoint);
        }

        public synchronized Checkpoint loadLatestCheckpoint(UUID runId) {
            return checkpoints.get(runId);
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

        synchronized String historyText() {
            StringBuilder text = new StringBuilder();
            for (int index = 0; index < history.size(); index++) {
                text.append(history.get(index).getStateJson()).append(' ');
            }
            return text.toString();
        }

        synchronized int countEvents(UUID runId, String type) {
            ArrayList<AgentEvent> list = events.get(runId);
            if (list == null) {
                return 0;
            }
            int count = 0;
            for (int index = 0; index < list.size(); index++) {
                if (type.equals(list.get(index).getEventType())) {
                    count++;
                }
            }
            return count;
        }
    }
}

