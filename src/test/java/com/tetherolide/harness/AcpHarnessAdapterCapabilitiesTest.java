package com.tetherolide.harness;

import java.io.IOException;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** ACP capability tests against a local JSON-RPC fixture. */
public class AcpHarnessAdapterCapabilitiesTest {

    @Test
    public void permissionRequestsAreTypedAndResponsePathReportsTransportGap()
            throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), arguments());
        HarnessRecordingListener listener = new HarnessRecordingListener();
        try {
            String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
            Assertions.assertEquals("s-1", session);
            HarnessDescriptor descriptor = adapter.descriptor();
            Assertions.assertTrue(descriptor.supportsStreaming());
            Assertions.assertTrue(descriptor.supportsApprovals());
            Assertions.assertNull(descriptor.getModelSelection());

            adapter.submit(session, "hello", listener);

            Assertions.assertTrue(listener.events.contains("session/update"));
            Assertions.assertTrue(listener.events.contains("session/request_permission"));
            Assertions.assertTrue(listener.kinds.contains(HarnessEvent.KIND_APPROVAL));
            Assertions.assertEquals("end_turn", listener.stopReason);
            Assertions.assertEquals(1, adapter.pendingApprovals().size());
            Assertions.assertEquals("s-1", adapter.inspectSession(session).getSessionId());

            try {
                adapter.resolveApproval(session,
                    adapter.pendingApprovals().get(0).getId(), true, "");
                Assertions.fail("ACP approval responses are not reachable through the transport");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("respond("),
                    expected.getMessage());
            }
        } finally {
            adapter.terminate("s-1");
        }
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.AcpFixtureAgent";
    }
}
