package com.tetherolide.harness;

import java.io.IOException;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Typed ACP session updates, error mapping and raw payload preservation. */
public class AcpHarnessAdapterTypedEventsTest {

    @Test
    public void sessionUpdatesAreTypedAndRawPayloadIsPreserved() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(), arguments("events"));
        AcpRecordingListener listener = new AcpRecordingListener();
        try {
            String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
            Assertions.assertEquals("s-typed", session);

            adapter.submit(session, "hello", listener);

            assertPermissionEvent(listener);
            assertToolEvents(listener);
            assertPlanEvents(listener);
            assertMessageUsageAndError(listener);
            assertRawPayloads(listener);
            Assertions.assertTrue(adapter.pendingApprovals().isEmpty(),
                "An error must fail the pending permission request");
            Assertions.assertEquals("ACP error", adapter.lastError());
        } finally {
            adapter.terminate("s-typed");
        }
    }

    @Test
    public void promptErrorIsTypedSanitizedAndFailsPendingWork() throws Exception {
        AcpHarnessAdapter adapter = new AcpHarnessAdapter(executable(),
            arguments("prompt-error"));
        AcpRecordingListener listener = new AcpRecordingListener();
        try {
            String session = adapter.createSession(System.getProperty("java.io.tmpdir"));
            boolean failed = false;
            try {
                adapter.submit(session, "hello", listener);
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "A JSON-RPC error must fail the prompt");

            HarnessEvent last = listener.typed.get(listener.typed.size() - 1);
            AcpEvent error = last.getAcpEvent();
            Assertions.assertNotNull(error);
            Assertions.assertTrue(error.isError());
            Assertions.assertFalse(error.getErrorMessage().contains("secret"));
            Assertions.assertEquals("error", adapter.inspectSession(session).getState());
            Assertions.assertTrue(adapter.pendingApprovals().isEmpty());

            boolean rejected = false;
            try {
                adapter.resolveApproval(session, "acp-approval-1", true, "");
            } catch (IOException expected) {
                rejected = expected.getMessage().contains("last ACP error");
            }
            Assertions.assertTrue(rejected,
                "Resolving failed work must explain the error instead of hanging");
        } finally {
            adapter.terminate("s-typed");
        }
    }

    private static void assertPermissionEvent(AcpRecordingListener listener) {
        Assertions.assertEquals("end_turn", listener.stopReason);
        Assertions.assertEquals(HarnessEvent.KIND_APPROVAL,
            listener.typed.get(0).getKind());
        Assertions.assertEquals(AcpEvent.TYPE_PERMISSION,
            listener.typed.get(0).getAcpEvent().getType());
    }

    private static void assertToolEvents(AcpRecordingListener listener) {
        AcpEvent tool = listener.first(AcpEvent.TYPE_TOOL_CALL);
        Assertions.assertNotNull(tool);
        Assertions.assertEquals("read file", tool.getTitle());
        Assertions.assertEquals("read", tool.getToolKind());
        Assertions.assertEquals("pending", tool.getStatus());
        Assertions.assertEquals("call-1", tool.getToolCallId());
        Assertions.assertEquals(1, tool.getLocations().size());
        Assertions.assertEquals("src/Main.java", tool.getLocations().get(0));

        AcpEvent toolUpdate = listener.first(AcpEvent.TYPE_TOOL_CALL_UPDATE);
        Assertions.assertNotNull(toolUpdate);
        Assertions.assertEquals("completed", toolUpdate.getStatus());
    }

    private static void assertPlanEvents(AcpRecordingListener listener) {
        AcpEvent plan = listener.first(AcpEvent.TYPE_PLAN);
        Assertions.assertNotNull(plan);
        Assertions.assertEquals(2, plan.getPlanEntries().size());
        Assertions.assertEquals("Inspect code", plan.getPlanEntries().get(0));
    }

    private static void assertMessageUsageAndError(AcpRecordingListener listener) {
        AcpEvent message = listener.first(AcpEvent.TYPE_AGENT_MESSAGE_CHUNK);
        Assertions.assertNotNull(message);
        Assertions.assertEquals("hello from agent", message.getText());

        AcpEvent usage = listener.first(AcpEvent.TYPE_USAGE_UPDATE);
        Assertions.assertNotNull(usage);
        Assertions.assertEquals("1234", usage.getUsageUsed());
        Assertions.assertEquals("200000", usage.getUsageSize());
        Assertions.assertEquals("1234", usage.getTotalTokens());

        AcpEvent error = listener.first(AcpEvent.TYPE_ERROR);
        Assertions.assertNotNull(error);
        Assertions.assertEquals("-32601", error.getErrorCode());
        Assertions.assertEquals(AcpEvent.ERROR_KIND_METHOD_NOT_FOUND,
            error.getErrorKind());
        Assertions.assertEquals("ACP error", error.getErrorMessage());
        Assertions.assertFalse(error.getErrorMessage().contains("secret"));
        Assertions.assertEquals("ACP error", listener.errors.get(0));
    }

    private static void assertRawPayloads(AcpRecordingListener listener) {
        for (int index = 0; index < listener.payloads.size(); index++) {
            AcpEvent typed = listener.typed.get(index).getAcpEvent();
            Assertions.assertNotNull(typed);
            Assertions.assertEquals(listener.payloads.get(index), typed.getRawPayload(),
                "Every typed event must keep its raw payload");
        }
    }

    private static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String arguments(String mode) {
        return "-cp " + System.getProperty("java.class.path")
            + " com.tetherolide.harness.AcpTypedFixtureAgent " + mode;
    }
}
