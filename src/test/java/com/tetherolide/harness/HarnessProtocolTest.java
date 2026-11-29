package com.tetherolide.harness;

import java.nio.file.Paths;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** End-to-end ACP and Codex protocol tests with a local JSON-RPC fixture. */
public class HarnessProtocolTest {

    @Test
    public void acpSessionPromptAndCancellationWork() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), arguments());
        RecordingListener listener = new RecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        Assertions.assertEquals("s-1", session);
        adapter.submit(session, "hello", listener);
        Assertions.assertEquals("end_turn", listener.stopReason);
        Assertions.assertTrue(listener.events.contains("session/update"));
        adapter.cancel(session);
        adapter.terminate(session);
    }

    @Test
    public void codexThreadAndTurnEventsWork() throws Exception {
        CodexHarnessAdapter adapter = new CodexHarnessAdapter(executable(), arguments());
        RecordingListener listener = new RecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        Assertions.assertEquals("thr-1", session);
        adapter.submit(session, "hello", listener);
        Assertions.assertEquals("completed", listener.stopReason);
        Assertions.assertTrue(listener.events.contains("turn/completed"));
        adapter.terminate(session);
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.TestJsonRpcAgent";
    }

    private static class RecordingListener implements HarnessListener {
        private final ArrayList<String> events = new ArrayList<String>();
        private String stopReason;
        public void onEvent(String method, String payloadJson) {
            events.add(method);
        }
        public void onError(String message) {
            Assertions.fail(message);
        }
        public void onComplete(String reason) {
            this.stopReason = reason;
        }
    }
}
