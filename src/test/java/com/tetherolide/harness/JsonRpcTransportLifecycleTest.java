package com.tetherolide.harness;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** JSON-RPC framing, disconnect, stderr drain, and server request id handling. */
public final class JsonRpcTransportLifecycleTest {

    @Test
    public void requestsCarryJsonRpcAndResponsesMayOmitIt() throws Exception {
        RecordingNotifications notifications = new RecordingNotifications();
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("jsonrpc"), null);
        transport.setNotificationHandler(notifications);
        transport.connect();
        try {
            String result = transport.request("ping", "{}", 10);
            Assertions.assertTrue(result.contains("\"ok\":true"), result);
            Assertions.assertTrue(notifications.awaitPayload("fixture/jsonrpc", 5000),
                "agent did not report the outgoing jsonrpc field");
            Assertions.assertTrue(notifications.payloadContaining("\"present\":true"),
                notifications.allPayloads());
        } finally {
            transport.close();
        }

        JsonRpcTransport lenient =
            new JsonRpcTransport(executable(), arguments("no-jsonrpc-response"), null);
        lenient.connect();
        try {
            String result = lenient.request("ping", "{}", 10);
            Assertions.assertTrue(result.contains("\"ok\":true"), result);
        } finally {
            lenient.close();
        }
    }

    @Test
    public void pendingRequestFailsWhenProcessExits() throws Exception {
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("exit"), null);
        transport.connect();
        long started = System.currentTimeMillis();
        try {
            transport.request("ping", "{}", 30);
            Assertions.fail("Expected the request to fail when the agent exits");
        } catch (IOException expected) {
            long elapsed = System.currentTimeMillis() - started;
            Assertions.assertTrue(elapsed < 10000,
                "request waited for its full timeout instead of the disconnect: " + elapsed);
            Assertions.assertTrue(expected.getMessage().contains("Harness"),
                expected.getMessage());
        } finally {
            transport.close();
        }
    }

    @Test
    public void stderrIsDrainedWithoutDeadlockAndStaysBounded() throws Exception {
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("stderr"), null);
        transport.connect();
        try {
            String result = transport.request("ping", "{}", 20);
            Assertions.assertTrue(result.contains("\"ok\":true"), result);
            String tail = transport.stderrTail();
            Assertions.assertTrue(tail.length() > 0, "stderr tail was not captured");
            Assertions.assertTrue(tail.length() <= 8 * 1024,
                "stderr tail is not bounded: " + tail.length());
        } finally {
            transport.close();
        }
    }

    @Test
    public void serverRequestIsAnsweredWithItsOriginalId() throws Exception {
        JsonRpcTransport transport = new JsonRpcTransport(executable(), arguments("approval"), null);
        RecordingNotifications notifications = new RecordingNotifications();
        RecordingRequestHandler handler = new RecordingRequestHandler(transport);
        transport.setNotificationHandler(notifications);
        transport.setRequestHandler(handler);
        transport.connect();
        try {
            transport.notify("approval/request", "{}");
            Assertions.assertTrue(notifications.awaitPayload("fixture/response", 5000),
                "agent did not receive the response: " + notifications.allPayloads());
            Assertions.assertEquals("req-7", handler.requestId);
            Assertions.assertNull(handler.failure, handler.failure);
            Assertions.assertTrue(notifications.payloadContaining("req-7"),
                notifications.allPayloads());
        } finally {
            transport.close();
        }
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments(String mode) {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.TransportFixtureAgent " + mode;
    }

    private static final class RecordingNotifications implements NotificationHandler {

        private final ArrayList<String> methods = new ArrayList<String>();
        private final ArrayList<String> payloads = new ArrayList<String>();

        public void onNotification(String method, String paramsJson) {
            synchronized (this) {
                methods.add(method);
                payloads.add(paramsJson);
                notifyAll();
            }
        }

        synchronized boolean awaitPayload(String method, long timeoutMillis) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMillis;
            while (true) {
                if (methods.contains(method)) {
                    return true;
                }
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    return false;
                }
                wait(remaining);
            }
        }

        synchronized boolean payloadContaining(String text) {
            for (int index = 0; index < payloads.size(); index++) {
                if (payloads.get(index).indexOf(text) >= 0) {
                    return true;
                }
            }
            return false;
        }

        synchronized String allPayloads() {
            return payloads.toString();
        }
    }

    private static final class RecordingRequestHandler
            implements JsonRpcTransport.RequestHandler {

        private final JsonRpcTransport transport;
        String requestId = "";
        String failure;

        RecordingRequestHandler(JsonRpcTransport transportValue) {
            this.transport = transportValue;
        }

        public void onRequest(String id, String method, String paramsJson) {
            this.requestId = id;
            try {
                transport.respond(id, "{\"decision\":\"approved\"}");
            } catch (IOException error) {
                this.failure = error.getMessage();
            }
        }
    }
}
