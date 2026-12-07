package com.tetherolide.harness;

import java.io.IOException;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Codex capability tests against a local JSON-RPC fixture. */
public class CodexHarnessAdapterCapabilitiesTest {

    @Test
    public void itemsApprovalsAndResultsAreInspectable() throws Exception {
        CodexHarnessAdapter adapter = new CodexHarnessAdapter(executable(), arguments());
        HarnessRecordingListener listener = new HarnessRecordingListener();
        try {
            String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
            Assertions.assertEquals("thr-1", session);
            HarnessDescriptor descriptor = adapter.descriptor();
            Assertions.assertTrue(descriptor.isExperimental());
            Assertions.assertEquals(CodexHarnessAdapter.PINNED_INTERFACE,
                descriptor.getVersion());
            Assertions.assertTrue(descriptor.supportsTools());
            Assertions.assertTrue(descriptor.supportsApprovals());

            adapter.submit(session, "hello", listener);

            Assertions.assertEquals("completed", listener.stopReason);
            Assertions.assertTrue(listener.events.contains("item/completed"));
            Assertions.assertTrue(listener.events.contains("execCommandApproval"));
            Assertions.assertTrue(listener.events.contains("turn/completed"));
            Assertions.assertTrue(listener.kinds.contains(HarnessEvent.KIND_APPROVAL));
            Assertions.assertTrue(listener.kinds.contains(HarnessEvent.KIND_TOOL));
            Assertions.assertEquals(1, adapter.pendingApprovals().size());
            Assertions.assertEquals(1, adapter.artifacts(session).size());
            Assertions.assertEquals("/tmp/out.txt",
                adapter.artifacts(session).get(0).getLocation());
            Assertions.assertEquals("completed",
                adapter.inspectSession(session).getState());

            try {
                adapter.resolveApproval(session,
                    adapter.pendingApprovals().get(0).getId(), false, "no");
                Assertions.fail("Codex approval responses are not reachable through the transport");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("respond("),
                    expected.getMessage());
            }
        } finally {
            adapter.terminate("thr-1");
        }
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments() {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.CodexFixtureAgent";
    }
}
