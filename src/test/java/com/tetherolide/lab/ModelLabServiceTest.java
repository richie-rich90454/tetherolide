package com.tetherolide.lab;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies parallel comparison, cancellation, deadlines and bounded history with fake adapters. */
public final class ModelLabServiceTest {

    @Test
    public void compareCapturesOutputUsageLatencyAndErrors() {
        ProviderAccount firstAccount = new ProviderAccount();
        firstAccount.setProviderId("alpha-provider");
        ProviderAccount secondAccount = new ProviderAccount();
        secondAccount.setProviderId("beta-provider");
        FakeAdapter firstAdapter = new FakeAdapter("alpha output");
        FakeAdapter secondAdapter = new FakeAdapter("unused");
        secondAdapter.fail = true;
        FakeSource source = new FakeSource(firstAccount, firstAdapter, secondAccount, secondAdapter);
        ModelLabService service = new ModelLabService(source);

        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"),
            "Compare this text");
        ComparisonResult result = service.compare(request);
        service.close();

        SideResult first = result.getFirst();
        Assertions.assertEquals("alpha output", first.getOutput());
        Assertions.assertEquals(15L, first.getUsage().getTotalTokens());
        Assertions.assertEquals("model-a", first.getModelId());
        Assertions.assertEquals("alpha-provider", first.getProviderId());
        Assertions.assertTrue(first.isCompleted());
        Assertions.assertEquals("", first.getError());
        Assertions.assertTrue(first.getLatencyMillis() >= 0L);
        Assertions.assertEquals("Compare this text", firstAdapter.receivedPrompt);
        Assertions.assertEquals("model-a", firstAdapter.receivedModelId);

        SideResult second = result.getSecond();
        Assertions.assertEquals("", second.getOutput());
        Assertions.assertTrue(second.getError().contains("provider rejected"));
        Assertions.assertFalse(second.isCompleted());
    }

    @Test
    public void historyIsBounded() {
        ProviderAccount account = new ProviderAccount();
        FakeSource source = new FakeSource(account, new FakeAdapter("yes"), account,
            new FakeAdapter("yes"));
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(account, "model-a"),
            new ComparisonSide(account, "model-b"), "");

        service.compare(request);
        request.setPrompt("second");
        service.compare(request);
        request.setPrompt("third");
        service.compare(request);

        List<ComparisonResult> history = service.history();
        Assertions.assertEquals(2, history.size());
        Assertions.assertEquals("second", history.get(0).getPrompt());
        Assertions.assertEquals("third", history.get(1).getPrompt());
        service.clearHistory();
        Assertions.assertEquals(0, service.history().size());
        service.close();
    }

    @Test
    public void timeoutCancelsHandleAndRecordsError() {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        FakeAdapter stalled = new FakeAdapter("never");
        stalled.neverComplete = true;
        FakeSource source = new FakeSource(firstAccount, new FakeAdapter("ok"),
            secondAccount, stalled);
        ModelLabService service = new ModelLabService(source, 1, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "timeout test");

        ComparisonResult result = service.compare(request);
        service.close();
        SideResult second = result.getSecond();
        Assertions.assertTrue(second.isCancelled());
        Assertions.assertTrue(second.getError().contains("No response within 1 seconds"));
        Assertions.assertTrue(stalled.lastHandle.cancelled);
        Assertions.assertEquals("", second.getOutput());
    }

    @Test
    public void bothSidesRunConcurrently() {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        SideTracker tracker = new SideTracker();
        CountDownLatch gate = new CountDownLatch(2);
        CountingAdapter first = new CountingAdapter("first output", tracker, gate,
            false, false, 0L);
        CountingAdapter second = new CountingAdapter("second output", tracker, gate,
            false, false, 0L);
        FakeSource source = new FakeSource(firstAccount, first, secondAccount, second);
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "parallel test");

        ComparisonResult result = service.compare(request);
        service.close();

        Assertions.assertEquals(2, tracker.maxActive());
        Assertions.assertEquals("first output", result.getFirst().getOutput());
        Assertions.assertEquals("second output", result.getSecond().getOutput());
        Assertions.assertTrue(result.getFirst().isCompleted());
        Assertions.assertTrue(result.getSecond().isCompleted());
    }

    @Test
    public void oneSideFailureCancelsTheOther() {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        SideTracker tracker = new SideTracker();
        CountDownLatch gate = new CountDownLatch(2);
        CountingAdapter failing = new CountingAdapter("", tracker, gate, true, false, 0L);
        CountingAdapter stalled = new CountingAdapter("", tracker, gate, false, true, 0L);
        FakeSource source = new FakeSource(firstAccount, failing, secondAccount, stalled);
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "failure test");

        ComparisonResult result = service.compare(request);
        service.close();

        Assertions.assertEquals(2, tracker.started());
        Assertions.assertTrue(result.getFirst().getError().contains("provider rejected"));
        Assertions.assertTrue(result.getSecond().isCancelled());
        Assertions.assertTrue(stalled.lastHandle.cancelled);
    }

    @Test
    public void globalConcurrencyNeverExceedsTwo() throws InterruptedException {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        SideTracker tracker = new SideTracker();
        CountingAdapter first = new CountingAdapter("fast", tracker, null,
            false, false, 40L);
        CountingAdapter second = new CountingAdapter("fast", tracker, null,
            false, false, 40L);
        FakeSource source = new FakeSource(firstAccount, first, secondAccount, second);
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        CompareCaller[] callers = new CompareCaller[3];
        for (int index = 0; index < callers.length; index++) {
            ComparisonRequest request = new ComparisonRequest(
                new ComparisonSide(firstAccount, "model-a"),
                new ComparisonSide(secondAccount, "model-b"), "run " + index);
            callers[index] = new CompareCaller(service, request);
            callers[index].start();
        }
        for (int index = 0; index < callers.length; index++) {
            callers[index].join(5000L);
        }
        service.close();

        Assertions.assertTrue(tracker.maxActive() <= 2);
        for (int index = 0; index < callers.length; index++) {
            Assertions.assertNotNull(callers[index].result);
            Assertions.assertEquals("fast", callers[index].result.getFirst().getOutput());
            Assertions.assertEquals("fast", callers[index].result.getSecond().getOutput());
        }
    }

    @Test
    public void globalDeadlineEndsSidesThatNeverReturnAHandle() throws InterruptedException {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        CountDownLatch release = new CountDownLatch(1);
        BlockingAdapter first = new BlockingAdapter(release);
        BlockingAdapter second = new BlockingAdapter(release);
        FakeSource source = new FakeSource(firstAccount, first, secondAccount, second);
        ModelLabService service = new ModelLabService(source, 1, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "deadline test");

        long startedAt = System.currentTimeMillis();
        ComparisonResult result = service.compare(request);
        long elapsed = System.currentTimeMillis() - startedAt;
        release.countDown();
        service.close();

        Assertions.assertTrue(elapsed < 4000L);
        Assertions.assertTrue(result.getFirst().isCancelled());
        Assertions.assertTrue(result.getSecond().isCancelled());
        Assertions.assertTrue(first.entered);
        Assertions.assertTrue(second.entered);
    }

    @Test
    public void compareAsyncReportsThroughNamedCallback() throws InterruptedException {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        FakeSource source = new FakeSource(firstAccount, new FakeAdapter("alpha"),
            secondAccount, new FakeAdapter("beta"));
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "async test");
        RecordingCallback callback = new RecordingCallback();

        long startedAt = System.currentTimeMillis();
        service.compareAsync(request, callback);
        long submitMillis = System.currentTimeMillis() - startedAt;

        Assertions.assertTrue(submitMillis < 1000L);
        Assertions.assertTrue(callback.awaitResult(3000L));
        Assertions.assertEquals("", callback.error);
        Assertions.assertNotNull(callback.result);
        Assertions.assertEquals("alpha", callback.result.getFirst().getOutput());
        Assertions.assertEquals("beta", callback.result.getSecond().getOutput());
        Assertions.assertEquals(1, service.history().size());
        service.close();
    }

    @Test
    public void cancelAllCancelsActiveComparison() throws InterruptedException {
        ProviderAccount firstAccount = new ProviderAccount();
        ProviderAccount secondAccount = new ProviderAccount();
        SideTracker tracker = new SideTracker();
        CountDownLatch gate = new CountDownLatch(2);
        CountingAdapter first = new CountingAdapter("", tracker, gate, false, true, 0L);
        CountingAdapter second = new CountingAdapter("", tracker, gate, false, true, 0L);
        FakeSource source = new FakeSource(firstAccount, first, secondAccount, second);
        ModelLabService service = new ModelLabService(source, 5, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(firstAccount, "model-a"),
            new ComparisonSide(secondAccount, "model-b"), "cancel test");
        RecordingCallback callback = new RecordingCallback();

        service.compareAsync(request, callback);
        boolean bothStarted = false;
        for (int attempt = 0; attempt < 100; attempt++) {
            if (tracker.started() >= 2) {
                bothStarted = true;
                break;
            }
            Thread.sleep(20L);
        }
        Assertions.assertTrue(bothStarted);
        service.cancelAll();

        Assertions.assertTrue(callback.awaitResult(3000L));
        Assertions.assertNotNull(callback.result);
        Assertions.assertTrue(callback.result.getFirst().isCancelled());
        Assertions.assertTrue(callback.result.getSecond().isCancelled());
        Assertions.assertTrue(first.lastHandle.cancelled);
        Assertions.assertTrue(second.lastHandle.cancelled);
        service.close();
    }

    @Test
    public void closeReleasesNamedThreads() throws InterruptedException {
        ProviderAccount account = new ProviderAccount();
        FakeSource source = new FakeSource(account, new FakeAdapter("ok"), account,
            new FakeAdapter("ok"));
        ModelLabService service = new ModelLabService(source, 1, 1024, 2);
        ComparisonRequest request = new ComparisonRequest(
            new ComparisonSide(account, "model-a"),
            new ComparisonSide(account, "model-b"), "lifecycle test");
        service.compare(request);
        service.shutdown();

        Assertions.assertTrue(service.isShutdown());
        boolean released = false;
        for (int attempt = 0; attempt < 100; attempt++) {
            if (countLabThreads() == 0) {
                released = true;
                break;
            }
            Thread.sleep(20L);
        }
        Assertions.assertTrue(released);
    }

    private int countLabThreads() {
        int count = 0;
        Thread[] threads = Thread.getAllStackTraces().keySet().toArray(new Thread[0]);
        for (int index = 0; index < threads.length; index++) {
            String name = threads[index].getName();
            if (name != null && name.startsWith("tetherolide-lab-")) {
                count++;
            }
        }
        return count;
    }

    private static final class FakeSource implements AdapterSource {

        private final ProviderAccount firstAccount;
        private final ProviderAdapter firstAdapter;
        private final ProviderAccount secondAccount;
        private final ProviderAdapter secondAdapter;

        FakeSource(ProviderAccount firstAccountValue, ProviderAdapter firstAdapterValue,
                   ProviderAccount secondAccountValue, ProviderAdapter secondAdapterValue) {
            this.firstAccount = firstAccountValue;
            this.firstAdapter = firstAdapterValue;
            this.secondAccount = secondAccountValue;
            this.secondAdapter = secondAdapterValue;
        }

        public ProviderAdapter adapterFor(ProviderAccount account) {
            if (account == this.firstAccount) {
                return this.firstAdapter;
            }
            if (account == this.secondAccount) {
                return this.secondAdapter;
            }
            return null;
        }
    }

    private static final class FakeAdapter implements ProviderAdapter {

        private final String output;
        private boolean fail;
        private boolean neverComplete;
        private String receivedPrompt = "";
        private String receivedModelId = "";
        private FakeHandle lastHandle;

        FakeAdapter(String outputValue) {
            this.output = outputValue;
        }

        public ProviderDescriptor descriptor() {
            return null;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.<Void>completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.<List<ModelDescriptor>>completedFuture(
                new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                                String modelId) {
            return CompletableFuture.<ModelCapabilities>completedFuture(null);
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.receivedPrompt = request.getMessages().get(0).getContent();
            this.receivedModelId = request.getModelId();
            FakeHandle handle = new FakeHandle();
            this.lastHandle = handle;
            if (this.fail) {
                listener.onError(new IllegalStateException("provider rejected request"));
                return handle;
            }
            if (this.neverComplete) {
                return handle;
            }
            InferenceChunk delta = new InferenceChunk();
            delta.setType(InferenceChunk.DELTA);
            delta.setText(this.output);
            listener.onChunk(delta);
            TokenUsage usage = new TokenUsage();
            usage.setPromptTokens(10);
            usage.setCompletionTokens(5);
            InferenceChunk usageChunk = new InferenceChunk();
            usageChunk.setType(InferenceChunk.USAGE);
            usageChunk.setUsage(usage);
            listener.onChunk(usageChunk);
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            done.setFinishReason("stop");
            listener.onChunk(done);
            listener.onComplete();
            handle.done = true;
            return handle;
        }
    }

    private static final class CountingAdapter implements ProviderAdapter {

        private final String output;
        private final SideTracker tracker;
        private final CountDownLatch gate;
        private final boolean fail;
        private final boolean stall;
        private final long holdMillis;
        private volatile FakeHandle lastHandle;

        CountingAdapter(String outputValue, SideTracker trackerValue, CountDownLatch gateValue,
                        boolean failValue, boolean stallValue, long holdMillisValue) {
            this.output = outputValue;
            this.tracker = trackerValue;
            this.gate = gateValue;
            this.fail = failValue;
            this.stall = stallValue;
            this.holdMillis = holdMillisValue;
        }

        public ProviderDescriptor descriptor() {
            return null;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.<Void>completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.<List<ModelDescriptor>>completedFuture(
                new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                                String modelId) {
            return CompletableFuture.<ModelCapabilities>completedFuture(null);
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.tracker.enter();
            FakeHandle handle = new FakeHandle();
            this.lastHandle = handle;
            try {
                if (this.gate != null) {
                    this.gate.countDown();
                    try {
                        this.gate.await(2L, TimeUnit.SECONDS);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (this.holdMillis > 0L) {
                    try {
                        Thread.sleep(this.holdMillis);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (this.fail) {
                    listener.onError(new IllegalStateException("provider rejected"));
                    return handle;
                }
                if (this.stall) {
                    return handle;
                }
                InferenceChunk delta = new InferenceChunk();
                delta.setType(InferenceChunk.DELTA);
                delta.setText(this.output);
                listener.onChunk(delta);
                InferenceChunk done = new InferenceChunk();
                done.setType(InferenceChunk.DONE);
                listener.onChunk(done);
                listener.onComplete();
                handle.done = true;
                return handle;
            } finally {
                this.tracker.exit();
            }
        }
    }

    private static final class BlockingAdapter implements ProviderAdapter {

        private final CountDownLatch release;
        private volatile boolean entered;

        BlockingAdapter(CountDownLatch releaseValue) {
            this.release = releaseValue;
        }

        public ProviderDescriptor descriptor() {
            return null;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.<Void>completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.<List<ModelDescriptor>>completedFuture(
                new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                                String modelId) {
            return CompletableFuture.<ModelCapabilities>completedFuture(null);
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.entered = true;
            try {
                this.release.await(5L, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            return new FakeHandle();
        }
    }

    private static final class SideTracker {

        private final AtomicInteger active = new AtomicInteger(0);
        private final AtomicInteger started = new AtomicInteger(0);
        private final AtomicInteger maximum = new AtomicInteger(0);

        void enter() {
            this.started.incrementAndGet();
            this.updateMaximum(this.active.incrementAndGet());
        }

        void exit() {
            this.active.decrementAndGet();
        }

        int started() {
            return this.started.get();
        }

        int maxActive() {
            return this.maximum.get();
        }

        private void updateMaximum(int value) {
            int observed = this.maximum.get();
            while (value > observed) {
                if (this.maximum.compareAndSet(observed, value)) {
                    return;
                }
                observed = this.maximum.get();
            }
        }
    }

    private static final class CompareCaller extends Thread {

        private final ModelLabService service;
        private final ComparisonRequest request;
        private volatile ComparisonResult result;

        CompareCaller(ModelLabService serviceValue, ComparisonRequest requestValue) {
            this.service = serviceValue;
            this.request = requestValue;
        }

        public void run() {
            this.result = this.service.compare(this.request);
        }
    }

    private static final class RecordingCallback implements ComparisonCallback {

        private final CountDownLatch done = new CountDownLatch(1);
        private volatile ComparisonResult result;
        private volatile String error = "";

        public void onComplete(ComparisonResult value) {
            this.result = value;
            this.done.countDown();
        }

        public void onError(String message) {
            this.error = message;
            this.done.countDown();
        }

        boolean awaitResult(long millis) throws InterruptedException {
            return this.done.await(millis, TimeUnit.MILLISECONDS);
        }
    }

    private static final class FakeHandle implements InferenceHandle {

        private volatile boolean cancelled;
        private volatile boolean done;

        public void cancel() {
            this.cancelled = true;
        }

        public boolean isCancelled() {
            return this.cancelled;
        }

        public boolean isDone() {
            return this.done || this.cancelled;
        }
    }
}
