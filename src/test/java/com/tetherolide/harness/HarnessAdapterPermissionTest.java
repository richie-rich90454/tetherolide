package com.tetherolide.harness;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Adapters must consult the gate before running anything they control. */
public class HarnessAdapterPermissionTest {

    @Test
    public void deniedAcpPermissionIsNotRecordedAndIsReported() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), acpArguments());
        CountingGate gate = new CountingGate(false);
        adapter.setPermissionGate(gate);
        HarnessRecordingListener listener = new HarnessRecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        try {
            adapter.submit(session, "hello", listener);
            Assertions.assertTrue(gate.calls > 0, "the gate must be consulted");
            Assertions.assertTrue(adapter.pendingApprovals().isEmpty(),
                "a denied permission must never become pending work");
            Assertions.assertFalse(listener.errors.isEmpty(),
                "a denied permission must be reported");
            Assertions.assertTrue(listener.errors.get(0).contains("refused"),
                listener.errors.get(0));
            Assertions.assertTrue(listener.events.toString().contains("request_permission"),
                "the raw permission event must still be preserved");
        } finally {
            adapter.terminate(session);
        }
    }

    @Test
    public void allowedAcpPermissionProceedsToPendingApproval() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), acpArguments());
        adapter.setPermissionGate(new CountingGate(true));
        HarnessRecordingListener listener = new HarnessRecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        try {
            adapter.submit(session, "hello", listener);
            Assertions.assertEquals(1, adapter.pendingApprovals().size());
            Assertions.assertTrue(listener.errors.isEmpty(), listener.errors.toString());
        } finally {
            adapter.terminate(session);
        }
    }

    @Test
    public void deniedClaudeCommandNeverStartsAProcess() throws Exception {
        Path workspace = Files.createTempDirectory("claude-deny-");
        ClaudeCodeHarnessAdapter adapter =
            new ClaudeCodeHarnessAdapter("definitely-not-a-real-executable");
        adapter.setPermissionGate(new CountingGate(false));
        HarnessRecordingListener listener = new HarnessRecordingListener();
        adapter.submit(workspace.toString(), "hello", listener);
        Assertions.assertEquals(1, listener.errors.size());
        Assertions.assertTrue(listener.errors.get(0).contains("refused"),
            listener.errors.get(0));
        Assertions.assertEquals("", listener.stopReason);
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String acpArguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.AcpFixtureAgent";
    }

    private static final class CountingGate implements HarnessPermissionGate {

        private final boolean allow;
        private int calls;

        CountingGate(boolean allowValue) {
            this.allow = allowValue;
        }

        public HarnessPermissionDecision check(HarnessPermissionRequest request) {
            calls++;
            if (allow) {
                return HarnessPermissionDecision.allow("test allows");
            }
            return HarnessPermissionDecision.deny("test denies " + request.getOperation());
        }
    }
}
