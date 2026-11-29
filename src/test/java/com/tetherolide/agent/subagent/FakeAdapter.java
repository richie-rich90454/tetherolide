package com.tetherolide.agent.subagent;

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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic adapter with answer, failure, blocking and tool-call modes. */
class FakeAdapter implements ProviderAdapter {

    static final String ANSWER = "answer";
    static final String FAIL = "fail";
    static final String BLOCK = "block";
    static final String TOOL_ONCE = "tool-once";

    private final String mode;
    private final String output;
    private final String failureMessage;
    private final CountDownLatch release;
    private final CountDownLatch started;
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger calls = new AtomicInteger();
    private final ArrayList<String> observed = new ArrayList<String>();
    private int peak;

    FakeAdapter(String modeValue, String outputValue, String failureValue,
                CountDownLatch releaseValue, CountDownLatch startedValue) {
        this.mode = modeValue;
        this.output = outputValue;
        this.failureMessage = failureValue;
        this.release = releaseValue;
        this.started = startedValue;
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
        int current = active.incrementAndGet();
        updatePeak(current);
        if (request.getMessages().size() > 0) {
            observe(request.getMessages().get(0).getContent());
        }
        try {
            if (BLOCK.equals(mode)) {
                started.countDown();
                waitForRelease();
            }
            emitBody(listener);
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
        } finally {
            active.decrementAndGet();
        }
        return new ImmediateHandle();
    }

    synchronized int peak() {
        return peak;
    }

    synchronized List<String> observed() {
        return new ArrayList<String>(observed);
    }

    private void waitForRelease() {
        if (release == null) {
            return;
        }
        try {
            release.await(5L, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void emitBody(StreamListener listener) {
        if (FAIL.equals(mode)) {
            InferenceChunk problem = new InferenceChunk();
            problem.setType(InferenceChunk.ERROR);
            problem.setText(failureMessage);
            listener.onChunk(problem);
            return;
        }
        if (TOOL_ONCE.equals(mode) && calls.getAndIncrement() == 0) {
            InferenceChunk call = new InferenceChunk();
            call.setType(InferenceChunk.TOOL_CALL);
            call.setToolCallJson("{\"name\":\"echo\",\"arguments\":\"{}\"}");
            listener.onChunk(call);
            return;
        }
        InferenceChunk text = new InferenceChunk();
        text.setType(InferenceChunk.DELTA);
        text.setText(output);
        listener.onChunk(text);
    }

    private synchronized void updatePeak(int value) {
        if (value > peak) {
            peak = value;
        }
    }

    private synchronized void observe(String text) {
        observed.add(text);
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
