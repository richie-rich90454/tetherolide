package com.tetherolide.provider.auth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * One-shot OAuth redirect listener bound to 127.0.0.1 on an ephemeral port.
 * It keeps the authorization code only until the caller takes it and never
 * writes query values to a log.
 */
final class LoopbackRedirectReceiver implements AutoCloseable {

    static final String CALLBACK_PATH = "/callback";

    private static final int MAX_QUERY_CHARS = 8192;
    private static final String[] KNOWN_ERRORS = {
        "access_denied", "invalid_request", "unauthorized_client",
        "unsupported_response_type", "invalid_scope", "server_error",
        "temporarily_unavailable"
    };

    private final HttpServer server;
    private final Object lock = new Object();
    private boolean received;
    private boolean canceled;
    private String code = "";
    private String state = "";
    private String error = "";

    LoopbackRedirectReceiver() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext(CALLBACK_PATH, new CallbackHandler());
        this.server.setExecutor(null);
        this.server.start();
    }

    int port() {
        return this.server.getAddress().getPort();
    }

    String redirectUri() {
        return "http://127.0.0.1:" + port() + CALLBACK_PATH;
    }

    RedirectResult await(long timeoutMillis) throws IOException {
        long deadline = deadline(timeoutMillis);
        synchronized (this.lock) {
            while (!this.received) {
                if (this.canceled) {
                    throw new IOException("OAuth authorization was canceled");
                }
                long remaining = remainingNanos(deadline);
                if (remaining <= 0L) {
                    throw new IOException("OAuth authorization timed out");
                }
                try {
                    this.lock.wait(remaining / 1000000L, (int) (remaining % 1000000L));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("OAuth authorization was interrupted", interrupted);
                }
            }
            return new RedirectResult(this.code, this.state, this.error);
        }
    }

    void cancel() {
        synchronized (this.lock) {
            this.canceled = true;
            this.lock.notifyAll();
        }
    }

    public void close() {
        this.server.stop(0);
    }

    private static long deadline(long timeoutMillis) {
        long now = System.nanoTime();
        long available = Long.MAX_VALUE - now;
        long requested = timeoutMillis <= 0L ? 0L : timeoutMillis * 1000000L;
        if (requested > available) {
            return Long.MAX_VALUE;
        }
        return now + requested;
    }

    private static long remainingNanos(long deadline) {
        return deadline - System.nanoTime();
    }

    private static String normalizeError(String value) {
        for (int index = 0; index < KNOWN_ERRORS.length; index++) {
            if (KNOWN_ERRORS[index].equals(value)) {
                return KNOWN_ERRORS[index];
            }
        }
        return "authorization_error";
    }

    /** Immutable result of one redirect; it is discarded after the exchange. */
    static final class RedirectResult {

        private final String code;
        private final String state;
        private final String error;

        RedirectResult(String codeValue, String stateValue, String errorValue) {
            this.code = codeValue == null ? "" : codeValue;
            this.state = stateValue == null ? "" : stateValue;
            this.error = errorValue == null ? "" : errorValue;
        }

        String getCode() {
            return this.code;
        }

        String getState() {
            return this.state;
        }

        String getError() {
            return this.error;
        }
    }

    private final class CallbackHandler implements HttpHandler {

        public void handle(HttpExchange exchange) throws IOException {
            try {
                if (!"GET".equals(exchange.getRequestMethod())) {
                    respond(exchange, 405, "Method not allowed");
                    return;
                }
                String query = exchange.getRequestURI().getRawQuery();
                if (query == null || query.length() > MAX_QUERY_CHARS) {
                    respond(exchange, 400, "Invalid callback");
                    return;
                }
                String receivedCode = "";
                String receivedState = "";
                String receivedError = "";
                String[] pairs = query.split("&");
                for (int index = 0; index < pairs.length; index++) {
                    int separator = pairs[index].indexOf('=');
                    String name = separator < 0 ? pairs[index]
                            : pairs[index].substring(0, separator);
                    String value = separator < 0 ? ""
                            : pairs[index].substring(separator + 1);
                    name = URLDecoder.decode(name, StandardCharsets.UTF_8);
                    value = URLDecoder.decode(value, StandardCharsets.UTF_8);
                    if ("code".equals(name) && receivedCode.length() == 0) {
                        receivedCode = value;
                    } else if ("state".equals(name) && receivedState.length() == 0) {
                        receivedState = value;
                    } else if ("error".equals(name) && receivedError.length() == 0) {
                        receivedError = normalizeError(value);
                    }
                }
                synchronized (lock) {
                    if (!received) {
                        code = receivedCode;
                        state = receivedState;
                        error = receivedError;
                        received = true;
                        lock.notifyAll();
                    }
                }
                respond(exchange, 200, "Authorization complete. You may close this window.");
            } finally {
                exchange.close();
            }
        }

        private void respond(HttpExchange exchange, int status, String message)
                throws IOException {
            byte[] body = message.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(status, body.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(body);
            } finally {
                output.close();
            }
        }
    }
}
