package com.tetherolide.harness;

import java.nio.file.Paths;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Approval decisions must reach the agent with the original request id. */
public final class HarnessApprovalResponseTest {

    @Test
    public void acpPermissionDecisionIsSentBackToTheAgent() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), acpArguments());
        HarnessRecordingListener listener = new HarnessRecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        try {
            adapter.submit(session, "hello", listener);
            List<HarnessApproval> approvals = adapter.pendingApprovals();
            Assertions.assertEquals(1, approvals.size());
            adapter.resolveApproval(session, approvals.get(0).getId(), true, "");
            Assertions.assertTrue(awaitPayload(listener, "perm-1", 5000),
                listener.payloads.toString());
            Assertions.assertEquals(0, adapter.pendingApprovals().size());
        } finally {
            adapter.terminate(session);
        }
    }

    @Test
    public void codexApprovalDecisionIsSentBackToTheAgent() throws Exception {
        CodexHarnessAdapter adapter = new CodexHarnessAdapter(executable(), codexArguments());
        HarnessRecordingListener listener = new HarnessRecordingListener();
        String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
        try {
            adapter.submit(session, "hello", listener);
            List<HarnessApproval> approvals = adapter.pendingApprovals();
            Assertions.assertEquals(1, approvals.size());
            adapter.resolveApproval(session, approvals.get(0).getId(), false, "no");
            Assertions.assertTrue(awaitPayload(listener, "appr-1", 5000),
                listener.payloads.toString());
            Assertions.assertEquals(0, adapter.pendingApprovals().size());
        } finally {
            adapter.terminate(session);
        }
    }

    private static boolean awaitPayload(HarnessRecordingListener listener, String text,
                                        long timeoutMillis) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            synchronized (listener.payloads) {
                for (int index = 0; index < listener.payloads.size(); index++) {
                    if (listener.payloads.get(index).indexOf(text) >= 0) {
                        return true;
                    }
                }
            }
            Thread.sleep(25);
        }
        return false;
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String acpArguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.AcpFixtureAgent";
    }

    private static String codexArguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.CodexFixtureAgent";
    }
}
