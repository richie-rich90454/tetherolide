package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** submit() must own exactly one run and must survive executor rejection. */
public class AgentCoordinatorDefectTest {

    public AgentCoordinatorDefectTest() {
    }

    @Test
    public void submitCreatesExactlyOneRunWithTheReturnedId() throws Exception {
        RecordingStore store = new RecordingStore();
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        CountDownLatch done = new CountDownLatch(1);
        LatchListener listener = new LatchListener(done);
        try {
            UUID returned = coordinator.submit(request(), listener);
            Assertions.assertTrue(done.await(10L, TimeUnit.SECONDS),
                "the submitted run did not finish");
            Assertions.assertNull(listener.error);
            Assertions.assertEquals(1, store.runCount(),
                "submit() created more than one run");
            Assertions.assertEquals(returned, store.onlyRunId());
            Assertions.assertEquals(returned, listener.completedRunId);
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    public void rejectedSubmissionNotifiesListenerAndClearsActive() {
        RecordingStore store = new RecordingStore();
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        coordinator.shutdown();
        LatchListener listener = new LatchListener(new CountDownLatch(1));
        try {
            coordinator.submit(request(), listener);
            Assertions.assertNotNull(listener.error,
                "a rejected submission must notify the listener");
            Assertions.assertEquals(0, coordinator.activeCount());
        } finally {
            coordinator.shutdown();
        }
    }

    private static AgentRequest request() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("coordinator-test");
        AgentRequest request = new AgentRequest();
        request.setTask("say done");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("coordinator-model");
        request.setAdapter(new AnsweringAdapter());
        request.setBudget(new AgentBudget());
        return request;
    }

    private static final class AnsweringAdapter implements ProviderAdapter {

        AnsweringAdapter() {
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("coordinator-test");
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
            InferenceChunk answer = new InferenceChunk();
            answer.setType(InferenceChunk.DELTA);
            answer.setText("done");
            listener.onChunk(answer);
            InferenceChunk finished = new InferenceChunk();
            finished.setType(InferenceChunk.DONE);
            finished.setFinishReason("stop");
            listener.onChunk(finished);
            listener.onComplete();
            return new CompletedHandle();
        }
    }

    private static final class CompletedHandle implements InferenceHandle {

        CompletedHandle() {
        }

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static final class LatchListener implements AgentListener {

        private final CountDownLatch done;
        private volatile String error;
        private volatile UUID completedRunId;

        LatchListener(CountDownLatch latch) {
            this.done = latch;
        }

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            this.completedRunId = run.getId();
            this.done.countDown();
        }

        public void onError(String message) {
            this.error = message;
            this.done.countDown();
        }
    }

    private static final class RecordingStore implements AgentStore {

        private final HashMap<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();

        RecordingStore() {
        }

        public synchronized void saveRun(AgentRun run) {
            this.runs.put(run.getId(), run);
        }

        public synchronized AgentRun loadRun(UUID runId) {
            return this.runs.get(runId);
        }

        public synchronized List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>(this.runs.values());
        }

        public void appendEvent(AgentEvent event) {
        }

        public List<AgentEvent> loadEvents(UUID runId) {
            return new ArrayList<AgentEvent>();
        }

        public void saveCheckpoint(Checkpoint checkpoint) {
        }

        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return null;
        }

        synchronized int runCount() {
            return this.runs.size();
        }

        synchronized UUID onlyRunId() {
            return this.runs.keySet().iterator().next();
        }
    }
}
