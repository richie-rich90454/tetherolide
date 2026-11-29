package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.tool.SimpleToolRegistry;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies bounded delegation, aggregation, cancellation and child isolation. */
public class SubagentManagerTest {

    @Test
    public void depthLimitRejectsDeepRequest() throws InterruptedException {
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(1);
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.ANSWER, "done", null, null, null);
        SubagentRequest request = makeRequest(UUID.randomUUID(), "too deep", adapter, null);
        request.setDepth(SubagentManager.MAX_DEPTH);
        UUID runId = manager.submit(request, listener);
        Assertions.assertNull(runId);
        Assertions.assertTrue(listener.awaitDone(5));
        SubagentResult result = listener.completed().get(0);
        Assertions.assertEquals(AgentState.FAILED, result.getState());
        Assertions.assertTrue(result.getError().contains("depth"));
        manager.shutdown();
    }

    @Test
    public void concurrencyIsBoundedToFourChildren() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(4);
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.BLOCK, "done", null, release, started);
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(8);
        UUID parent = UUID.randomUUID();
        for (int index = 0; index < 8; index++) {
            UUID runId = manager.submit(makeRequest(parent, "child-" + index, adapter, null),
                listener);
            Assertions.assertNotNull(runId);
        }
        Assertions.assertTrue(started.await(5L, TimeUnit.SECONDS));
        Assertions.assertEquals(4, manager.runningCount());
        Assertions.assertEquals(4, manager.queuedCount());
        release.countDown();
        Assertions.assertTrue(manager.waitForIdle(10L));
        Assertions.assertEquals(8, manager.results().size());
        Assertions.assertEquals(4, adapter.peak());
        Assertions.assertTrue(listener.awaitDone(5));
        manager.shutdown();
    }

    @Test
    public void queueIsBoundedToSixteenPendingChildren() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(4);
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.BLOCK, "done", null, release, started);
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(21);
        UUID parent = UUID.randomUUID();
        int rejected = 0;
        for (int index = 0; index < 21; index++) {
            UUID runId = manager.submit(makeRequest(parent, "child-" + index, adapter, null),
                listener);
            if (runId == null) {
                rejected++;
            }
        }
        Assertions.assertEquals(1, rejected);
        Assertions.assertTrue(manager.queuedCount() <= SubagentManager.QUEUE_CAPACITY);
        release.countDown();
        Assertions.assertTrue(manager.waitForIdle(10L));
        Assertions.assertTrue(listener.awaitDone(5));
        manager.shutdown();
    }

    @Test
    public void aggregationPropagatesChildFailure() throws InterruptedException {
        MemoryAgentStore store = new MemoryAgentStore();
        SubagentManager manager = new SubagentManager(store, new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(2);
        UUID parent = UUID.randomUUID();
        FakeAdapter good = new FakeAdapter(FakeAdapter.ANSWER, "good-output", null, null, null);
        FakeAdapter bad = new FakeAdapter(FakeAdapter.FAIL, "", "model exploded", null, null);
        manager.submit(makeRequest(parent, "good task", good, null), listener);
        manager.submit(makeRequest(parent, "bad task", bad, null), listener);
        Assertions.assertTrue(manager.waitForIdle(10L));
        Assertions.assertEquals(2, manager.results().size());
        SubagentResult aggregate = manager.aggregate(parent, "combined task");
        Assertions.assertEquals(AgentState.FAILED, aggregate.getState());
        Assertions.assertNotNull(aggregate.getError());
        Assertions.assertTrue(aggregate.getError().contains("model exploded"));
        Assertions.assertTrue(aggregate.getOutput().contains("good-output"));
        Assertions.assertNotNull(aggregate.getCheckpointId());
        Assertions.assertTrue(store.checkpointCount() > 0);
        manager.shutdown();
    }

    @Test
    public void cancelAllCancelsEveryChild() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(3);
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.BLOCK, "done", null, release, started);
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(3);
        UUID parent = UUID.randomUUID();
        for (int index = 0; index < 3; index++) {
            Assertions.assertNotNull(manager.submit(
                makeRequest(parent, "child-" + index, adapter, null), listener));
        }
        Assertions.assertTrue(started.await(5L, TimeUnit.SECONDS));
        manager.cancelAll();
        release.countDown();
        Assertions.assertTrue(manager.waitForIdle(10L));
        List<SubagentResult> results = manager.results();
        Assertions.assertEquals(3, results.size());
        for (int index = 0; index < results.size(); index++) {
            Assertions.assertEquals(AgentState.CANCELLED, results.get(index).getState());
        }
        manager.shutdown();
    }

    @Test
    public void permissionRequestsCarryParentAgentId() throws InterruptedException {
        UUID parent = UUID.randomUUID();
        RecordingPermissionEngine permissions = new RecordingPermissionEngine();
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.TOOL_ONCE, "done", null, null, null);
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(1);
        manager.submit(makeRequest(parent, "use a tool", adapter, permissions), listener);
        Assertions.assertTrue(manager.waitForIdle(10L));
        Assertions.assertTrue(permissions.count() > 0);
        String expected = Ids.text(parent);
        List<String> observed = permissions.agentIds();
        for (int index = 0; index < observed.size(); index++) {
            Assertions.assertEquals(expected, observed.get(index));
        }
        manager.shutdown();
    }

    @Test
    public void childrenKeepSeparateMessageHistories() throws InterruptedException {
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.ANSWER, "done", null, null, null);
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        RecordingSubagentListener listener = new RecordingSubagentListener(2);
        UUID parent = UUID.randomUUID();
        manager.submit(makeRequest(parent, "alpha", adapter, null), listener);
        manager.submit(makeRequest(parent, "beta", adapter, null), listener);
        Assertions.assertTrue(manager.waitForIdle(10L));
        List<String> observed = adapter.observed();
        Assertions.assertEquals(2, observed.size());
        Assertions.assertTrue(observed.contains("alpha"));
        Assertions.assertTrue(observed.contains("beta"));
        Assertions.assertTrue(listener.progressCount() > 0);
        manager.shutdown();
    }

    private SubagentRequest makeRequest(UUID parentId, String task, FakeAdapter adapter,
                                        PermissionEngine permissions) {
        SubagentRequest request = new SubagentRequest();
        request.setParentRunId(parentId);
        request.setTask(task);
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setModelId("test-model");
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("local-test");
        request.setAccount(account);
        request.setAdapter(adapter);
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new FakeTool("echo"));
        request.setTools(tools);
        request.setPermissions(permissions);
        request.setApprovals(new AutoApprove());
        request.setBudget(new AgentBudget());
        request.setDepth(0);
        return request;
    }

    private static class AutoApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }
}
