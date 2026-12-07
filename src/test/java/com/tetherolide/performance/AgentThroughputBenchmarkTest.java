package com.tetherolide.performance;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentState;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** FULL_PLAN 24: model switching, cancellation latency, and concurrent agents. */
public class AgentThroughputBenchmarkTest {

    private static final int CONCURRENT_RUNS = 4;
    private static final int SWITCH_ROUNDS = 4;
    private static final long SWITCH_CEILING_MILLIS = 5000L;
    private static final long CANCEL_CEILING_MILLIS = 5000L;
    private static final long CONCURRENT_CEILING_MILLIS = 30000L;

    @Test
    @Timeout(120)
    public void modelSwitchingBetweenRunsIsFast() throws Exception {
        AgentCoordinator coordinator = new AgentCoordinator(
            new BenchmarkSupport.RecordingStore(), new CacheMetrics());
        try {
            String[] models = { "benchmark-model-a", "benchmark-model-b" };
            long slowest = 0L;
            for (int round = 0; round < SWITCH_ROUNDS; round++) {
                String model = models[round % models.length];
                CountDownLatch done = new CountDownLatch(1);
                BenchmarkSupport.LatchListener listener =
                    new BenchmarkSupport.LatchListener(done);
                long start = System.nanoTime();
                coordinator.submit(request(model, new BenchmarkSupport.AnsweringAdapter("ok")),
                    listener);
                Assertions.assertTrue(listener.await(10), "run did not finish: " + model);
                long elapsed = System.nanoTime() - start;
                if (elapsed > slowest) {
                    slowest = elapsed;
                }
                Assertions.assertNull(listener.getError());
                Assertions.assertNotNull(listener.getCompletedRun());
                Assertions.assertEquals(model, listener.getCompletedRun().getModelId());
                Assertions.assertTrue(elapsed / 1000000L <= SWITCH_CEILING_MILLIS,
                    "switching to " + model + " took " + BenchmarkSupport.millis(elapsed) + " ms");
            }
            System.out.println("[agents] model switch rounds: " + SWITCH_ROUNDS
                + ", slowest: " + BenchmarkSupport.millis(slowest) + " ms");
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    @Timeout(120)
    public void cancellingAnInFlightRunPropagatesQuickly() throws Exception {
        AgentCoordinator coordinator = new AgentCoordinator(
            new BenchmarkSupport.RecordingStore(), new CacheMetrics());
        BenchmarkSupport.GatedAdapter adapter = new BenchmarkSupport.GatedAdapter();
        try {
            CountDownLatch done = new CountDownLatch(1);
            BenchmarkSupport.LatchListener listener =
                new BenchmarkSupport.LatchListener(done);
            UUID runId = coordinator.submit(request("benchmark-cancel", adapter), listener);
            Assertions.assertTrue(adapter.awaitStarted(10), "the fixture never started");

            long start = System.nanoTime();
            coordinator.cancel(runId);
            adapter.release();
            Assertions.assertTrue(listener.await(10), "the cancelled run did not finish");
            long elapsed = System.nanoTime() - start;

            Assertions.assertNull(listener.getError());
            Assertions.assertNotNull(listener.getLastState());
            Assertions.assertEquals(AgentState.CANCELLED, listener.getLastState().getState());
            Assertions.assertTrue(elapsed / 1000000L <= CANCEL_CEILING_MILLIS,
                "cancellation took " + BenchmarkSupport.millis(elapsed) + " ms");
            System.out.println("[agents] cancellation propagation: "
                + BenchmarkSupport.millis(elapsed) + " ms");
        } finally {
            adapter.shutdown();
            coordinator.shutdown();
        }
    }

    @Test
    @Timeout(120)
    public void concurrentRunsFinishWithoutErrors() throws Exception {
        AgentCoordinator coordinator = new AgentCoordinator(
            new BenchmarkSupport.RecordingStore(), new CacheMetrics());
        try {
            BenchmarkSupport.AnsweringAdapter adapter =
                new BenchmarkSupport.AnsweringAdapter("concurrent answer");
            BenchmarkSupport.LatchListener[] listeners =
                new BenchmarkSupport.LatchListener[CONCURRENT_RUNS];
            long start = System.nanoTime();
            for (int index = 0; index < CONCURRENT_RUNS; index++) {
                listeners[index] = new BenchmarkSupport.LatchListener(new CountDownLatch(1));
                coordinator.submit(request("concurrent-" + index, adapter), listeners[index]);
            }
            for (int index = 0; index < CONCURRENT_RUNS; index++) {
                Assertions.assertTrue(listeners[index].await(20),
                    "concurrent run " + index + " did not finish");
                Assertions.assertNull(listeners[index].getError(),
                    "concurrent run " + index + " failed");
                Assertions.assertNotNull(listeners[index].getCompletedRun());
            }
            long elapsed = System.nanoTime() - start;
            Assertions.assertTrue(elapsed / 1000000L <= CONCURRENT_CEILING_MILLIS,
                "concurrent runs took " + BenchmarkSupport.millis(elapsed) + " ms");
            double perSecond = CONCURRENT_RUNS / (elapsed / 1000000000.0);
            System.out.println("[agents] " + CONCURRENT_RUNS + " concurrent runs in "
                + BenchmarkSupport.millis(elapsed) + " ms (" + perSecond + " runs/s)");
        } finally {
            coordinator.shutdown();
        }
    }

    private static AgentRequest request(String modelId,
                                        com.tetherolide.provider.ProviderAdapter adapter) {
        AgentRequest request = new AgentRequest();
        request.setTask("Answer briefly.");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(BenchmarkSupport.account());
        request.setModelId(modelId);
        request.setAdapter(adapter);
        request.setBudget(new AgentBudget());
        return request;
    }
}
