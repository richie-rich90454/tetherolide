package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.tool.SimpleToolRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies completed children release their runner graph without losing aggregation. */
public class SubagentManagerBoundedResultsTest {

    @Test
    public void completedSubmissionsRemainAggregatableAfterRelease() throws InterruptedException {
        SubagentManager manager = new SubagentManager(new MemoryAgentStore(), new CacheMetrics());
        int submitted = 100;
        RecordingSubagentListener listener = new RecordingSubagentListener(submitted);
        FakeAdapter adapter = new FakeAdapter(FakeAdapter.ANSWER, "done", null, null, null);
        UUID parent = UUID.randomUUID();
        for (int index = 0; index < submitted; index++) {
            manager.submit(makeRequest(parent, "child-" + index, adapter), listener);
        }
        Assertions.assertTrue(manager.waitForIdle(10L));
        Assertions.assertTrue(listener.awaitDone(10));
        Assertions.assertEquals(submitted, manager.results().size());
        SubagentResult aggregate = manager.aggregate(parent, "combined");
        int occurrences = count(aggregate.getOutput(), "done");
        Assertions.assertEquals(submitted, occurrences,
            "Aggregation must still see every child result after handles are released");
        manager.shutdown();
    }

    private static int count(String text, String needle) {
        if (text == null) {
            return 0;
        }
        int total = 0;
        int position = text.indexOf(needle);
        while (position >= 0) {
            total++;
            position = text.indexOf(needle, position + needle.length());
        }
        return total;
    }

    private SubagentRequest makeRequest(UUID parentId, String task, FakeAdapter adapter) {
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
        request.setBudget(new AgentBudget());
        request.setDepth(0);
        return request;
    }
}
