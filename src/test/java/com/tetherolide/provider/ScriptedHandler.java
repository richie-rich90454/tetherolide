package com.tetherolide.provider;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Scripted HttpHandler fixture: replies in order (the last reply repeats) and
 * records every request. No live provider is contacted.
 */
final class ScriptedHandler implements HttpHandler {

    /** One scripted HTTP reply. */
    static final class Reply {

        private final int status;
        private final String body;
        private final long delayMillis;

        Reply(int statusValue, String bodyValue, long delayValue) {
            this.status = statusValue;
            this.body = bodyValue;
            this.delayMillis = delayValue;
        }
    }

    /** One observed request. */
    static final class Recorded {

        private final String method;
        private final String path;
        private final String query;
        private final String authorization;
        private final String prefer;
        private final String body;

        Recorded(String methodValue, String pathValue, String queryValue,
                String authorizationValue, String preferValue, String bodyValue) {
            this.method = methodValue;
            this.path = pathValue;
            this.query = queryValue;
            this.authorization = authorizationValue;
            this.prefer = preferValue;
            this.body = bodyValue;
        }

        String getMethod() {
            return method;
        }

        String getPath() {
            return path;
        }

        String getQuery() {
            return query;
        }

        String getAuthorization() {
            return authorization;
        }

        String getPrefer() {
            return prefer;
        }

        String getBody() {
            return body;
        }
    }

    private final ArrayList<Reply> replies = new ArrayList<Reply>();
    private final ArrayList<Recorded> requests = new ArrayList<Recorded>();
    private final CountDownLatch firstGet = new CountDownLatch(1);

    synchronized void add(int status, String body) {
        replies.add(new Reply(status, body, 0L));
    }

    synchronized void add(int status, String body, long delayMillis) {
        replies.add(new Reply(status, body, delayMillis));
    }

    boolean awaitFirstGet(long timeoutMillis) throws InterruptedException {
        return firstGet.await(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    synchronized int count() {
        return requests.size();
    }

    synchronized Recorded request(int index) {
        return requests.get(index);
    }

    synchronized List<Recorded> snapshot() {
        return new ArrayList<Recorded>(requests);
    }

    /** Number of recorded requests with the given method. */
    synchronized int countMethod(String method) {
        int total = 0;
        for (int index = 0; index < requests.size(); index++) {
            if (method.equals(requests.get(index).getMethod())) {
                total++;
            }
        }
        return total;
    }

    /** Waits until a request with the given method was recorded. */
    boolean awaitMethod(String method, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (countMethod(method) > 0) {
                return true;
            }
            Thread.sleep(20L);
        }
        return countMethod(method) > 0;
    }

    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getQuery();
        String authorization = header(exchange, "Authorization");
        String prefer = header(exchange, "Prefer");
        String body = read(exchange);
        if ("GET".equals(method)) {
            firstGet.countDown();
        }
        Reply reply;
        synchronized (this) {
            requests.add(new Recorded(method, path, query == null ? "" : query,
                    authorization, prefer, body));
            if (replies.size() > 1) {
                reply = replies.remove(0);
            } else if (replies.size() == 1) {
                reply = replies.get(0);
            } else {
                reply = new Reply(500, "{\"error\":\"no scripted reply\"}", 0L);
            }
        }
        if (reply.delayMillis > 0) {
            pause(reply.delayMillis);
        }
        byte[] bytes = reply.body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(reply.status, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
        exchange.close();
    }

    private String read(HttpExchange exchange) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        while (true) {
            int count = exchange.getRequestBody().read(chunk);
            if (count < 0) {
                break;
            }
            buffer.write(chunk, 0, count);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private String header(HttpExchange exchange, String name) {
        List<String> values = exchange.getRequestHeaders().get(name);
        if (values == null || values.size() == 0) {
            return "";
        }
        return values.get(0);
    }

    private void pause(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
