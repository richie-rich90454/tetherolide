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
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** OpenCode capability tests against a local named-handler HTTP fixture. */
public class OpenCodeHarnessCapabilitiesTest {

    private static final String SESSION_ID = "sess-1";
    private static final String MESSAGES = "[{\"info\":{\"role\":\"assistant\"},\"parts\":["
        + "{\"type\":\"tool\",\"tool\":\"bash\",\"state\":{\"status\":\"completed\"}},"
        + "{\"type\":\"file\",\"path\":\"/tmp/report.txt\",\"mime\":\"text/plain\","
        + "\"filename\":\"report.txt\"}]}]";

    @Test
    public void modelSelectionStreamingApprovalsAndArtifactsWork() throws Exception {
        OpenCodeFixtureHandler handler = new OpenCodeFixtureHandler();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        try {
            OpenCodeHarnessAdapter adapter = new OpenCodeHarnessAdapter(baseUrl(server));
            String session = adapter.createSession("C:/workspace");
            Assertions.assertEquals(SESSION_ID, session);

            adapter.selectModel("anthropic", "claude-sonnet");
            Assertions.assertEquals("anthropic", adapter.getSelectedProvider());
            Assertions.assertEquals("claude-sonnet", adapter.getSelectedModel());
            HarnessRecordingListener listener = new HarnessRecordingListener();
            adapter.submit(session, "hello", listener);
            Assertions.assertTrue(handler.promptBody.contains(
                "\"model\":{\"providerID\":\"anthropic\",\"modelID\":\"claude-sonnet\"}"),
                handler.promptBody);
            Assertions.assertEquals("end_turn", listener.stopReason);

            HarnessRecordingListener streamListener = new HarnessRecordingListener();
            adapter.submitStreaming(session, "stream please", streamListener);
            Assertions.assertEquals("idle", streamListener.stopReason);
            Assertions.assertTrue(streamListener.events.contains("event"));
            Assertions.assertTrue(streamListener.kinds.contains(HarnessEvent.KIND_TOOL));
            Assertions.assertTrue(streamListener.kinds.contains(HarnessEvent.KIND_APPROVAL));

            Assertions.assertEquals(1, adapter.pendingApprovals().size());
            adapter.resolveApproval(session,
                adapter.pendingApprovals().get(0).getId(), true, "looks safe");
            Assertions.assertTrue(handler.permissionBody.contains("\"response\":\"once\""));
            Assertions.assertTrue(handler.permissionBody.contains("\"reason\":\"looks safe\""));
            Assertions.assertEquals(0, adapter.pendingApprovals().size());

            List<HarnessArtifact> artifacts = adapter.artifacts(session);
            Assertions.assertEquals(1, artifacts.size());
            Assertions.assertEquals("report.txt", artifacts.get(0).getName());
            Assertions.assertEquals("/tmp/report.txt", artifacts.get(0).getLocation());

            List<String> tools = adapter.toolNames(session);
            Assertions.assertEquals(1, tools.size());
            Assertions.assertEquals("bash", tools.get(0));

            Assertions.assertTrue(adapter.listProviders().contains("anthropic"));
            HarnessSessionInfo info = adapter.inspectSession(session);
            Assertions.assertEquals("C:/workspace", info.getWorkspace());

            adapter.terminate(session);
            Assertions.assertTrue(handler.calls.contains("DELETE /api/session/" + SESSION_ID));
        } finally {
            server.stop(0);
        }
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static final class OpenCodeFixtureHandler implements HttpHandler {

        final ArrayList<String> calls = new ArrayList<String>();
        String promptBody = "";
        String permissionBody = "";

        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            calls.add(method + " " + path);
            String body = read(exchange);
            if (!dispatch(exchange, method, path, body)) {
                respond(exchange, 404, "{}");
            }
        }

        /** Routes one request in the fixture's original precedence order. */
        private boolean dispatch(HttpExchange exchange, String method, String path, String body)
                throws IOException {
            if (dispatchConversation(exchange, method, path, body)) {
                return true;
            }
            return dispatchSessionAndConfig(exchange, method, path, body);
        }

        private boolean dispatchConversation(HttpExchange exchange, String method, String path,
                String body) throws IOException {
            if (path.equals("/api/session") && method.equals("POST")) {
                respond(exchange, 200, "{\"id\":\"" + SESSION_ID + "\"}");
                return true;
            }
            if (method.equals("POST") && path.endsWith("/prompt")) {
                promptBody = body;
                respond(exchange, 200, "{}");
                return true;
            }
            if (method.equals("POST") && path.endsWith("/wait")) {
                respond(exchange, 200, "{}");
                return true;
            }
            if (method.equals("GET") && path.endsWith("/message")) {
                respond(exchange, 200, MESSAGES);
                return true;
            }
            return false;
        }

        private boolean dispatchSessionAndConfig(HttpExchange exchange, String method,
                String path, String body) throws IOException {
            if (method.equals("GET") && path.equals("/api/event")) {
                streamEvents(exchange);
                return true;
            }
            if (method.equals("POST") && path.indexOf("/permissions/") >= 0) {
                permissionBody = body;
                respond(exchange, 200, "{}");
                return true;
            }
            if (method.equals("GET") && path.equals("/api/config/providers")) {
                respond(exchange, 200, "{\"providers\":[{\"id\":\"anthropic\"}]}");
                return true;
            }
            if (method.equals("GET") && path.startsWith("/api/session/")) {
                respond(exchange, 200, "{\"id\":\"" + SESSION_ID
                    + "\",\"directory\":\"C:/workspace\",\"state\":\"idle\"}");
                return true;
            }
            if (method.equals("DELETE") && path.startsWith("/api/session/")) {
                respond(exchange, 200, "");
                return true;
            }
            return false;
        }

        private static void streamEvents(HttpExchange exchange) throws IOException {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            OutputStream output = exchange.getResponseBody();
            try {
                writeEvent(output, "{\"type\":\"message.part.updated\",\"sessionID\":\""
                    + SESSION_ID + "\",\"part\":{\"type\":\"tool\",\"tool\":\"bash\"}}");
                writeEvent(output, "{\"type\":\"permission.updated\",\"sessionID\":\""
                    + SESSION_ID + "\",\"id\":\"perm-1\",\"title\":\"run bash\"}");
                writeEvent(output, "{\"type\":\"session.idle\",\"sessionID\":\""
                    + SESSION_ID + "\"}");
            } finally {
                output.close();
                exchange.close();
            }
        }

        private static void writeEvent(OutputStream output, String payload) throws IOException {
            output.write(("data: " + payload + "\n\n").getBytes(StandardCharsets.UTF_8));
            output.flush();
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
}
