package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

/** Cancellation must unblock a read that is stalled inside the response stream. */
public final class HttpInferenceHandleCancellationTest {

    @Test
    public void cancelUnblocksAStalledRead() throws Exception {
        StalledStream stream = new StalledStream();
        HttpInferenceHandle handle = new HttpInferenceHandle();
        handle.setResponseStream(stream);
        ReadTask task = new ReadTask(stream);
        Thread reader = new Thread(task, "stalled-read");
        reader.start();
        stream.awaitReading();
        handle.cancel();
        reader.join(2000L);

        assertFalse(reader.isAlive(), "The blocked read must return after cancel().");
        assertTrue(task.finished);
        assertTrue(stream.isClosed());
    }

    private static final class ReadTask implements Runnable {
        private final InputStream stream;
        private volatile boolean finished;

        ReadTask(InputStream value) {
            this.stream = value;
        }

        public void run() {
            try {
                stream.read();
            } catch (Throwable expected) {
                // Closing the stream from another thread surfaces as an IOException.
            } finally {
                finished = true;
            }
        }
    }

    private static final class StalledStream extends InputStream {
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
