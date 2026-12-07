package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.InferenceLifecycle;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** Lifecycle transitions and idempotent cancellation of the HTTP handle. */
class HttpInferenceHandleLifecycleTest {

    @Test
    void startsCreatedThenRunsWhenTheWorkerIsAttached() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        assertEquals(InferenceLifecycle.CREATED, handle.lifecycle());
        assertEquals("", handle.lifecycleReason());

        handle.setWorker(new CompletableFuture<Void>());
        assertEquals(InferenceLifecycle.RUNNING, handle.lifecycle());
        assertEquals("request started", handle.lifecycleReason());
    }

    @Test
    void completesAfterTheResponseFinishes() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setWorker(new CompletableFuture<Void>());
        handle.markDone();
        assertEquals(InferenceLifecycle.COMPLETED, handle.lifecycle());
        assertTrue(handle.lifecycle().isTerminal());
    }

    @Test
    void failureKeepsTheStateButNotTheProviderMessage() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setWorker(new CompletableFuture<Void>());
        handle.markFailed(new IOException("secret sk-test echoed"));
        assertEquals(InferenceLifecycle.FAILED, handle.lifecycle());
        assertEquals("failed: IOException", handle.lifecycleReason());
        assertFalse(handle.lifecycleReason().contains("sk-test"));
    }

    @Test
    void rejectedRequestFailsFromCreated() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        RecordingListener listener = new RecordingListener();
        handle.failNow(new IOException("worker pool is full"), listener);
        assertEquals(InferenceLifecycle.FAILED, handle.lifecycle());
        assertTrue(handle.isDone());
    }

    @Test
    void cancelIsIdempotentAndTerminal() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setWorker(new CompletableFuture<Void>());
        handle.cancel();
        String reason = handle.lifecycleReason();
        handle.cancel();
        assertEquals(InferenceLifecycle.CANCELLED, handle.lifecycle());
        assertEquals(reason, handle.lifecycleReason());
        assertEquals("cancelled by caller", reason);
        assertTrue(handle.isCancelled());
    }

    @Test
    void aLateCancelCannotReviveAFinishedRequest() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setWorker(new CompletableFuture<Void>());
        handle.markDone();
        handle.cancel();
        assertEquals(InferenceLifecycle.COMPLETED, handle.lifecycle());
    }
}
