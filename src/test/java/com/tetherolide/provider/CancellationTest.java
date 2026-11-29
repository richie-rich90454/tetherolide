package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class CancellationTest {

    private static final String STREAM = "data: {\"choices\":[{\"index\":0,"
            + "\"delta\":{\"content\":\"one\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"two\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"three\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"four\"}}]}\n\n"
            + "data: [DONE]\n\n";

    @Test
    void cancellationStopsChunkDelivery() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        handler.chunked = true;
        handler.delayMillis = 120;
        handler.initialDelayMillis = 300;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("cancel-test");
            descriptor.setBaseUrl(server.baseUrl());
            descriptor.setModelsPath("/v1/models");
            MemoryCredentialStore store = new MemoryCredentialStore();
            store.store("key-1", "sk-test");
            ProviderAccount account = new ProviderAccount();
            account.setCredentialRef("key-1");
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(descriptor, store);
            RecordingListener listener = new RecordingListener();
            listener.cancelOnFirstDelta = true;
            InferenceRequest request = new InferenceRequest();
            request.setAccount(account);
            request.setModelId("test-model");
            request.setStreaming(true);
            request.getMessages().add(new RequestMessage("user", "Hello"));
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(request, listener);
            listener.handle = handle;
            waitUntilDone(handle);
            assertTrue(handle.isCancelled());
            assertTrue(handle.isDone());
            int delivered = listener.chunks.size();
            Thread.sleep(300);
            assertEquals(delivered, listener.chunks.size());
            assertFalse(listener.complete);
            assertNull(listener.error);
            for (int index = 0; index < listener.chunks.size(); index++) {
                assertFalse(InferenceChunk.DONE.equals(listener.chunks.get(index).getType()));
            }
        } finally {
            server.stop();
        }
    }

    private void waitUntilDone(HttpInferenceHandle handle) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (!handle.isDone() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(handle.isDone());
    }

    @Test
    void handleReportsCancellationWithoutAnActiveRequest() throws IOException {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.cancel();
        assertTrue(handle.isCancelled());
        assertTrue(handle.isDone());
    }
}
