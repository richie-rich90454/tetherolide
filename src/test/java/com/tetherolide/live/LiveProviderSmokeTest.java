package com.tetherolide.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Optional live-provider smoke checks; skipped without environment configuration. */
public class LiveProviderSmokeTest {

    @Test
    public void nonStreamingCompletionReportsUsage() throws Exception {
        Assumptions.assumeTrue(LiveConfig.isConfigured(), LiveConfig.skipMessage());
        OpenAiCompatibleAdapter adapter = newAdapter();
        LiveListener listener = new LiveListener();
        long started = System.currentTimeMillis();
        boolean passed = false;
        try {
            adapter.execute(request(LiveConfig.modelId(), false), listener);
            assertTrue(listener.finished.await(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "non-streaming completion timed out");
            assertNull(listener.error);
            assertTrue(listener.complete);
            assertTrue(text(listener).length() > 0);
            TokenUsage reported = usage(listener);
            assertNotNull(reported, "non-streaming usage counters were not reported");
            assertTrue(reported.getPromptTokens() > 0, "prompt tokens were not counted");
            assertTrue(reported.getCompletionTokens() > 0, "completion tokens were not counted");
            assertTrue(hasChunk(listener, InferenceChunk.DONE));
            passed = true;
        } finally {
            LiveResults.record("non-streaming completion", passed,
                    System.currentTimeMillis() - started);
            LiveResults.recordUsage("non-streaming completion", usage(listener));
        }
    }

    @Test
    public void streamingCompletionReportsUsage() throws Exception {
        Assumptions.assumeTrue(LiveConfig.isConfigured(), LiveConfig.skipMessage());
        OpenAiCompatibleAdapter adapter = newAdapter();
        LiveListener listener = new LiveListener();
        long started = System.currentTimeMillis();
        boolean passed = false;
        try {
            adapter.execute(request(LiveConfig.modelId(), true), listener);
            assertTrue(listener.finished.await(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "streaming completion timed out");
            assertNull(listener.error);
            assertTrue(listener.complete);
            assertTrue(text(listener).length() > 0);
            TokenUsage reported = usage(listener);
            assertNotNull(reported, "streaming usage counters were not reported");
            assertTrue(reported.getPromptTokens() > 0, "prompt tokens were not counted");
            assertTrue(reported.getCompletionTokens() > 0, "completion tokens were not counted");
            assertTrue(hasChunk(listener, InferenceChunk.DONE));
            passed = true;
        } finally {
            LiveResults.record("streaming completion", passed,
                    System.currentTimeMillis() - started);
            LiveResults.recordUsage("streaming completion", usage(listener));
        }
    }

    @Test
    public void streamingCompletionCanBeCanceled() throws Exception {
        Assumptions.assumeTrue(LiveConfig.isConfigured(), LiveConfig.skipMessage());
        OpenAiCompatibleAdapter adapter = newAdapter();
        LiveListener listener = new LiveListener();
        listener.cancelOnFirstDelta = true;
        long started = System.currentTimeMillis();
        boolean passed = false;
        try {
            InferenceHandle handle = adapter.execute(request(LiveConfig.modelId(), true), listener);
            listener.handle = handle;
            listener.ready.countDown();
            assertTrue(listener.firstDelta.await(LiveConfig.TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "no streaming delta arrived before the timeout");
            assertTrue(handle.isCancelled());
            assertTrue(handle.isDone());
            int delivered = listener.chunks.size();
            Thread.sleep(200);
            assertEquals(delivered, listener.chunks.size(), "chunks arrived after cancellation");
            assertFalse(listener.complete);
            assertNull(listener.error);
            assertFalse(hasChunk(listener, InferenceChunk.DONE));
            passed = true;
        } finally {
            LiveResults.record("streaming cancellation", passed,
                    System.currentTimeMillis() - started);
        }
    }

    static OpenAiCompatibleAdapter newAdapter() {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("live-openai-compatible");
        descriptor.setBaseUrl(LiveConfig.baseUrl());
        descriptor.setModelsPath("/v1/models");
        return new OpenAiCompatibleAdapter(descriptor, LiveConfig.newCredentialStore());
    }

    static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("live-openai-compatible");
        account.setCredentialRef(LiveConfig.credentialRef());
        return account;
    }

    static InferenceRequest request(String modelId, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account());
        request.setModelId(modelId);
        request.setStreaming(streaming);
        request.setSystemInstruction("Reply with one short word only.");
        request.setTemperature(0.0);
        request.setMaxTokens(16);
        request.getMessages().add(new RequestMessage("user", "Say OK."));
        return request;
    }

    static String text(LiveListener listener) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (InferenceChunk.DELTA.equals(chunk.getType())) {
                result.append(chunk.getText());
            }
        }
        return result.toString();
    }

    static TokenUsage usage(LiveListener listener) {
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (InferenceChunk.USAGE.equals(chunk.getType())) {
                return chunk.getUsage();
            }
        }
        return null;
    }

    static boolean hasChunk(LiveListener listener, String type) {
        for (int index = 0; index < listener.chunks.size(); index++) {
            if (type.equals(listener.chunks.get(index).getType())) {
                return true;
            }
        }
        return false;
    }

    static final class LiveListener implements StreamListener {

        final ArrayList<InferenceChunk> chunks = new ArrayList<InferenceChunk>();
        final CountDownLatch finished = new CountDownLatch(1);
        final CountDownLatch firstDelta = new CountDownLatch(1);
        final CountDownLatch ready = new CountDownLatch(1);
        volatile Throwable error;
        volatile boolean complete;
        volatile boolean cancelOnFirstDelta;
        volatile InferenceHandle handle;

        public void onChunk(InferenceChunk chunk) {
            boolean delta = InferenceChunk.DELTA.equals(chunk.getType());
            // The handle is published just after execute returns; wait for it before canceling.
            if (cancelOnFirstDelta && delta) {
                try {
                    ready.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            chunks.add(chunk);
            if (cancelOnFirstDelta && delta && handle != null) {
                handle.cancel();
            }
            if (delta) {
                firstDelta.countDown();
            }
        }

        public void onError(Throwable failure) {
            error = failure;
            finished.countDown();
        }

        public void onComplete() {
            complete = true;
            finished.countDown();
        }
    }
}
