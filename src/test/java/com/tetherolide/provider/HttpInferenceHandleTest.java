package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

/** Cancellation must unblock a stalled response read, and rejection must report an error. */
class HttpInferenceHandleTest {

    @Test
    void cancelClosesRetainedStreamAndUnblocksRead() throws Exception {
        BlockingInputStream stream = new BlockingInputStream();
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setResponseStream(stream);
        ReadTask task = new ReadTask(stream);
        Thread reader = new Thread(task, "stalled-read");
        reader.start();
        stream.awaitReading();
        handle.cancel();
        reader.join(2000);
        assertFalse(reader.isAlive());
        assertTrue(task.finished);
        assertTrue(stream.isClosed());
    }

    @Test
    void streamRetainedAfterCancelIsClosedImmediately() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.cancel();
        BlockingInputStream stream = new BlockingInputStream();
        handle.setResponseStream(stream);
        assertTrue(stream.isClosed());
    }

    @Test
    void failNowReportsErrorAndMarksDone() {
        HttpInferenceHandle handle = new HttpInferenceHandle();
        RecordingListener listener = new RecordingListener();
        handle.failNow(new IOException("worker pool is full"), listener);
        assertTrue(handle.isDone());
        assertNotNull(listener.error);
        assertEquals("worker pool is full", listener.error.getMessage());
        assertFalse(listener.complete);
    }

    private static final class ReadTask implements Runnable {

        private final InputStream stream;
        private volatile boolean finished;
        private volatile Throwable failure;

        ReadTask(InputStream value) {
            this.stream = value;
        }

        public void run() {
            try {
                stream.read();
            } catch (Throwable error) {
                failure = error;
            } finally {
                finished = true;
            }
        }
    }

    private static final class BlockingInputStream extends InputStream {

        private final Object lock = new Object();
        private final CountDownLatch reading = new CountDownLatch(1);
        private boolean closed;

        public int read() throws IOException {
            reading.countDown();
            synchronized (lock) {
                while (!closed) {
                    try {
                        lock.wait();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException("interrupted", interrupted);
                    }
                }
            }
            throw new IOException("stream closed");
        }

        public void close() {
            synchronized (lock) {
                closed = true;
                lock.notifyAll();
            }
        }

        boolean isClosed() {
            synchronized (lock) {
                return closed;
            }
        }

        void awaitReading() throws InterruptedException {
            reading.await();
        }
    }
}
