package com.tetherolide.provider;

import java.io.IOException;
import java.net.URI;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Bounded WebSocket transport built on {@link java.net.http.WebSocket}.
 *
 * Bounds: one inbound message is capped at {@link #MAX_MESSAGE_CHARS} and at
 * most {@link #QUEUE_CAPACITY} complete messages are buffered. Exceeding either
 * bound aborts the socket and reports a clear failure instead of growing
 * memory. Only text messages are supported.
 */
public final class WebSocketTransport implements AutoCloseable {

    public static final int MAX_MESSAGE_CHARS = 256 * 1024;
    public static final int QUEUE_CAPACITY = 64;

    private static final long POLL_MILLIS = 250L;

    private final WebSocket socket;
    private final MessageListener listener;

    private WebSocketTransport(WebSocket socketValue, MessageListener listenerValue) {
        this.socket = socketValue;
        this.listener = listenerValue;
    }

    /** Connects to a ws:// or wss:// endpoint, failing clearly when unsupported. */
    public static WebSocketTransport connect(String url, long timeoutMillis) throws IOException {
        if (url == null || url.length() == 0) {
            throw new IOException("WebSocket endpoint is not configured");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid WebSocket URL");
        }
        String scheme = uri.getScheme();
        if (!"ws".equals(scheme) && !"wss".equals(scheme)) {
            throw new IOException("WebSocket endpoint must use ws:// or wss://");
        }
        MessageListener listener = new MessageListener();
        WebSocket socket;
        try {
            CompletableFuture<WebSocket> pending = ProviderHttp.CLIENT.newWebSocketBuilder()
                    .connectTimeout(Duration.ofMillis(timeoutMillis))
                    .buildAsync(uri, listener);
            socket = pending.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("WebSocket connection interrupted");
        } catch (ExecutionException failed) {
            // Why: the failure cause can include the URL; never copy provider detail.
            throw new IOException("WebSocket connection failed");
        } catch (TimeoutException timedOut) {
            throw new IOException("WebSocket connection timed out");
        }
        return new WebSocketTransport(socket, listener);
    }

    public void sendText(String text, long timeoutMillis) throws IOException {
        if (text == null) {
            throw new IOException("WebSocket message is required");
        }
        listener.checkFailure();
        try {
            socket.sendText(text, true).get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("WebSocket send interrupted");
        } catch (ExecutionException failed) {
            throw new IOException("WebSocket send failed");
        } catch (TimeoutException timedOut) {
            throw new IOException("WebSocket send timed out");
        }
    }

    /** Blocks for the next complete text message; returns null after a clean close. */
    public String nextMessage(long timeoutMillis) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            listener.checkFailure();
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                throw new IOException("WebSocket receive timed out");
            }
            long wait = Math.min(remaining, POLL_MILLIS);
            String message;
            try {
                message = listener.queue.poll(wait, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("WebSocket receive interrupted");
            }
            if (message != null) {
                return message;
            }
            if (listener.closed && listener.queue.isEmpty()) {
                return null; // why: the queue is drained and closed
            }
        }
    }

    public void close() {
        listener.closed = true;
        try {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException failed) {
            socket.abort();
        } catch (TimeoutException timedOut) {
            socket.abort();
        } catch (IllegalStateException alreadyClosing) {
            socket.abort();
        }
    }

    /** Bounds message size and queue depth; failures wake blocked readers. */
    private static final class MessageListener implements WebSocket.Listener {

        private final ArrayBlockingQueue<String> queue =
                new ArrayBlockingQueue<String>(QUEUE_CAPACITY);
        private final StringBuilder partial = new StringBuilder();
        private volatile IOException failure;
        private volatile boolean closed;

        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            if (failure != null) {
                return null; // why: a prior failure stops further handling
            }
            partial.append(data);
            if (partial.length() > MAX_MESSAGE_CHARS) {
                fail(webSocket, new IOException(
                        "WebSocket message exceeds " + MAX_MESSAGE_CHARS + " characters"));
                return null; // why: the message was already failed
            }
            if (last) {
                String message = partial.toString();
                partial.setLength(0);
                if (!queue.offer(message)) {
                    fail(webSocket, new IOException("WebSocket receive queue is full"));
                    return null; // why: the queue is full and the stream failed
                }
            }
            webSocket.request(1);
            return null; // why: the listener callback has no value to return
        }

        public CompletionStage<?> onBinary(WebSocket webSocket, java.nio.ByteBuffer data,
                                           boolean last) {
            fail(webSocket, new IOException("WebSocket binary messages are not supported"));
            return null; // why: binary frames are not supported
        }

        public void onError(WebSocket webSocket, Throwable error) {
            if (failure == null) {
                // Why: the cause can include the endpoint; report a stable message only.
                failure = new IOException("WebSocket transport failed");
            }
        }

        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed = true;
            return null; // why: the close callback has no value to return
        }

        void checkFailure() throws IOException {
            if (failure != null) {
                throw failure;
            }
        }

        private void fail(WebSocket webSocket, IOException error) {
            if (failure == null) {
                failure = error;
            }
            webSocket.abort();
        }
    }
}
