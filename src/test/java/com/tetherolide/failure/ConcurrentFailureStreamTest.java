package com.tetherolide.failure;

import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Four simultaneous fake streams with isolated collectors and one failing stream. */
public class ConcurrentFailureStreamTest {

    private static final int STREAM_COUNT = 4;
    private static final int CHUNK_COUNT = 12;
    private static final int CAPACITY = 128;
    private static final int FAILURE_INDEX = 2;

    @Test
    public void fourStreamsStayIsolatedWhenOneFails() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(STREAM_COUNT);
        CountDownLatch gate = new CountDownLatch(1);
        try {
            EmittingAdapter adapter = new EmittingAdapter(
                workers, gate, STREAM_COUNT, CHUNK_COUNT, "stream" + FAILURE_INDEX);
            ArrayList<FailureCollector> collectors = new ArrayList<FailureCollector>();
            ArrayList<InferenceHandle> handles = new ArrayList<InferenceHandle>();
            for (int index = 0; index < STREAM_COUNT; index++) {
                InferenceRequest request = new InferenceRequest();
                request.setModelId("stream" + index);
                FailureCollector collector = new FailureCollector(CAPACITY);
                handles.add(adapter.execute(request, collector));
                collectors.add(collector);
            }
            gate.countDown();
            Assertions.assertTrue(adapter.awaitCompletion(10), "Streams did not finish");

            for (int index = 0; index < STREAM_COUNT; index++) {
                FailureCollector collector = collectors.get(index);
                Assertions.assertTrue(handles.get(index).isDone());
                Assertions.assertFalse(handles.get(index).isCancelled());
                String ownPrefix = "stream" + index + ":";
                if (index == FAILURE_INDEX) {
                    Assertions.assertEquals("stream stream2 failed", collector.getError());
                    Assertions.assertTrue(collector.isComplete());
                    Assertions.assertNull(collector.getFinishReason());
                } else {
                    Assertions.assertNull(collector.getError());
                    Assertions.assertTrue(collector.isComplete());
                    Assertions.assertEquals("stop", collector.getFinishReason());
                    Assertions.assertTrue(collector.getText().startsWith(ownPrefix + "0"));
                    Assertions.assertEquals(CAPACITY, collector.getText().length());
                    Assertions.assertTrue(collector.getDropped() > 0);
                }
                Assertions.assertTrue(collector.getText().length() <= CAPACITY);
                for (int other = 0; other < STREAM_COUNT; other++) {
                    if (other != index) {
                        Assertions.assertFalse(collector.getText().contains("stream" + other + ":"));
                    }
                }
            }
        } finally {
            workers.shutdownNow();
        }
    }
}
