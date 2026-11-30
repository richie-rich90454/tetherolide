package com.tetherolide.e2e;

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

/** Local adapter that emits a named tool call, usage and completion without a network. */
final class ToolCallAgentAdapter implements ProviderAdapter {

    private final ProviderDescriptor descriptor = new ProviderDescriptor();
    private final String modelId;
    private final String toolCallJson;
    private int invocations;

    ToolCallAgentAdapter(String modelValue, String callValue) {
        this.modelId = modelValue;
        this.toolCallJson = callValue;
        this.descriptor.setId("native-fixture");
        this.descriptor.setDisplayName("Native fixture");
        this.descriptor.setProtocol("openai-compatible");
    }

    public ProviderDescriptor descriptor() {
        return descriptor;
    }

    public CompletionStage<Void> validate(ProviderAccount account) {
        return CompletableFuture.completedFuture(null);
    }

    public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
        return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
    }

    public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account, String id) {
        return CompletableFuture.completedFuture(new ModelCapabilities());
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        invocations++;
        ImmediateInferenceHandle handle = new ImmediateInferenceHandle();
        InferenceChunk text = new InferenceChunk();
        text.setType(InferenceChunk.DELTA);
        text.setText("Writing the integration note.");
        listener.onChunk(text);
        if (toolCallJson.length() > 0 && invocations == 1) {
            InferenceChunk call = new InferenceChunk();
            call.setType(InferenceChunk.TOOL_CALL);
            call.setToolCallJson(toolCallJson);
            listener.onChunk(call);
        }
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(50);
        usage.setCompletionTokens(8);
        usage.setCachedTokens(4);
        InferenceChunk usageChunk = new InferenceChunk();
        usageChunk.setType(InferenceChunk.USAGE);
        usageChunk.setUsage(usage);
        listener.onChunk(usageChunk);
        InferenceChunk done = new InferenceChunk();
        done.setType(InferenceChunk.DONE);
        done.setFinishReason("stop");
        listener.onChunk(done);
        listener.onComplete();
        handle.markDone();
        return handle;
    }

    String getModelId() {
        return modelId;
    }

    int getInvocations() {
        return invocations;
    }

    private static final class ImmediateInferenceHandle implements InferenceHandle {

        private volatile boolean cancelled;
        private volatile boolean done;

        public void cancel() {
            cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isDone() {
            return done;
        }

        void markDone() {
            done = true;
        }
    }
}
