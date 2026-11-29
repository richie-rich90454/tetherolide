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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies comparison execution, timeout handling and bounded history with fake adapters. */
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
        SideResult second = result.getSecond();
        Assertions.assertTrue(second.isCancelled());
        Assertions.assertTrue(second.getError().contains("No response within 1 seconds"));
        Assertions.assertTrue(stalled.lastHandle.cancelled);
        Assertions.assertEquals("", second.getOutput());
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
