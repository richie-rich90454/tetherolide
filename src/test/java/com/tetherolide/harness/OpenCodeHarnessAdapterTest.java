package com.tetherolide.harness;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Exercises the documented OpenCode HTTP paths against a local named-handler server. */
public class OpenCodeHarnessAdapterTest {

    private static final String SESSION_ID = "sess-fixture";
    private static final String MESSAGES = "[{\"role\":\"assistant\",\"content\":\"ok\"}]";

    @Test
    public void createSessionPostsDirectoryAndReadsSessionId() throws Exception {
        OpenCodeFixtureHandler handler = new OpenCodeFixtureHandler();
        HttpServer server = start(handler);
        try {
            OpenCodeHarnessAdapter adapter = new OpenCodeHarnessAdapter(baseUrl(server) + "/");
            Assertions.assertEquals(SESSION_ID, adapter.createSession("C:/workspace"));
            Assertions.assertEquals("POST /api/session", handler.calls.get(0));
            Assertions.assertTrue(handler.createBody.contains("\"directory\":\"C:/workspace\""));
            HarnessDescriptor descriptor = adapter.descriptor();
            Assertions.assertEquals("opencode", descriptor.getId());
            Assertions.assertTrue(descriptor.isAvailable());
            Assertions.assertFalse(descriptor.isExperimental());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void submitPromptsWaitsAndForwardsMessages() throws Exception {
        OpenCodeFixtureHandler handler = new OpenCodeFixtureHandler();
        HttpServer server = start(handler);
        try {
            OpenCodeHarnessAdapter adapter = new OpenCodeHarnessAdapter(baseUrl(server));
            RecordingListener listener = new RecordingListener();
            adapter.submit(SESSION_ID, "hello", listener);
            Assertions.assertEquals("end_turn", listener.stopReason);
            Assertions.assertTrue(listener.events.contains("messages"));
            Assertions.assertTrue(listener.payloads.contains(MESSAGES));
            Assertions.assertTrue(listener.errors.isEmpty());
            Assertions.assertTrue(handler.calls.contains(
                "POST /api/session/" + SESSION_ID + "/prompt"));
            Assertions.assertTrue(handler.calls.contains(
                "POST /api/experimental/session/" + SESSION_ID + "/wait"));
            Assertions.assertTrue(handler.calls.contains(
                "GET /api/session/" + SESSION_ID + "/message"));
            Assertions.assertTrue(handler.promptBody.contains("\"text\":\"hello\""));
            Assertions.assertEquals("{}", handler.waitBody.trim());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void cancelAndTerminateUseInterruptAndDelete() throws Exception {
        OpenCodeFixtureHandler handler = new OpenCodeFixtureHandler();
        HttpServer server = start(handler);
        try {
            OpenCodeHarnessAdapter adapter = new OpenCodeHarnessAdapter(baseUrl(server));
            adapter.cancel(SESSION_ID);
            adapter.terminate(SESSION_ID);
            Assertions.assertTrue(handler.calls.contains(
                "POST /api/session/" + SESSION_ID + "/interrupt"));
            Assertions.assertTrue(handler.calls.contains(
                "DELETE /api/session/" + SESSION_ID));
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void httpErrorsAndMissingSessionIdAreNormalized() throws Exception {
        OpenCodeFixtureHandler handler = new OpenCodeFixtureHandler();
        HttpServer server = start(handler);
        try {
            OpenCodeHarnessAdapter adapter = new OpenCodeHarnessAdapter(baseUrl(server));
            handler.errorPath = "/api/session/" + SESSION_ID + "/prompt";
            handler.errorStatus = 503;
            try {
                adapter.submit(SESSION_ID, "hello", new RecordingListener());
                Assertions.fail("An HTTP error must not be reported as success");
            } catch (IllegalStateException expected) {
                Assertions.assertTrue(expected.getMessage().contains("503"), expected.getMessage());
            }

            handler.errorPath = "/api/session/" + SESSION_ID + "/message";
            handler.errorStatus = 404;
            try {
                adapter.submit(SESSION_ID, "hello", new RecordingListener());
                Assertions.fail("A failed message read must not be reported as success");
            } catch (IllegalStateException expected) {
                Assertions.assertTrue(expected.getMessage().contains("404"), expected.getMessage());
            }

            handler.errorPath = "";
            handler.sessionId = "";
            try {
                adapter.createSession("C:/workspace");
                Assertions.fail("A missing session id must not be reported as success");
            } catch (IllegalStateException expected) {
                Assertions.assertTrue(expected.getMessage().contains("session id"),
                    expected.getMessage());
            }
            Assertions.assertEquals("opencode",
                new OpenCodeHarnessAdapter("").descriptor().getId());
            Assertions.assertFalse(new OpenCodeHarnessAdapter("").descriptor().isAvailable());
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer start(OpenCodeFixtureHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return server;
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static final class OpenCodeFixtureHandler implements HttpHandler {

        final ArrayList<String> calls = new ArrayList<String>();
        String sessionId = SESSION_ID;
        String createBody = "";
        String promptBody = "";
        String waitBody = "";
        String errorPath = "";
        int errorStatus = 503;

        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            calls.add(method + " " + path);
            String body = read(exchange);
            if (path.equals(errorPath)) {
                respond(exchange, errorStatus, "{\"error\":\"fixture\"}");
                return;
            }
            if (path.equals("/api/session") && method.equals("POST")) {
                createBody = body;
                respond(exchange, 200, "{\"id\":\"" + sessionId + "\"}");
                return;
            }
            if (method.equals("POST") && path.endsWith("/prompt")) {
                promptBody = body;
                respond(exchange, 200, "{}");
                return;
            }
            if (method.equals("POST") && path.endsWith("/wait")) {
                waitBody = body;
                respond(exchange, 200, "{}");
                return;
            }
            if (method.equals("GET") && path.endsWith("/message")) {
                respond(exchange, 200, MESSAGES);
                return;
            }
            if (method.equals("POST") && path.endsWith("/interrupt")) {
                respond(exchange, 200, "{}");
                return;
            }
            if (method.equals("DELETE") && path.startsWith("/api/session/")) {
                respond(exchange, 200, "");
                return;
            }
            respond(exchange, 404, "{}");
        }

        private static void respond(HttpExchange exchange, int status, String body)
                throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                if (bytes.length > 0) {
                    output.write(bytes);
                }
            } finally {
                output.close();
            }
            exchange.close();
        }

        private static String read(HttpExchange exchange) throws IOException {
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
    }

    private static final class RecordingListener implements HarnessListener {

        final ArrayList<String> events = new ArrayList<String>();
        final ArrayList<String> payloads = new ArrayList<String>();
        final ArrayList<String> errors = new ArrayList<String>();
        String stopReason = "";

        public void onEvent(String method, String payloadJson) {
            events.add(method);
            payloads.add(payloadJson);
        }

        public void onError(String message) {
            errors.add(message);
        }

        public void onComplete(String reason) {
            this.stopReason = reason;
        }
    }
}
