package com.tetherolide.harness;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Capability declarations must distinguish unknown from unsupported. */
public class HarnessDescriptorCapabilitiesTest {

    @Test
    public void capabilitiesDefaultToUnknown() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        Assertions.assertNull(descriptor.getStreaming());
        Assertions.assertFalse(descriptor.supportsStreaming());
        Assertions.assertNull(descriptor.getApprovals());
        Assertions.assertFalse(descriptor.supportsApprovals());
    }

    @Test
    public void capabilitiesCanBeDeclaredSupportedOrUnsupported() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setStreaming(Boolean.TRUE);
        descriptor.setTools(Boolean.FALSE);
        Assertions.assertTrue(descriptor.supportsStreaming());
        Assertions.assertEquals(Boolean.FALSE, descriptor.getTools());
        Assertions.assertFalse(descriptor.supportsTools());
    }

    @Test
    public void eventClassificationKeepsUnknownMethodsUnknown() {
        HarnessEvent event = HarnessEvent.from("vendor/custom/thing", "{\"a\":1}");
        Assertions.assertEquals(HarnessEvent.KIND_UNKNOWN, event.getKind());
        Assertions.assertEquals("vendor/custom/thing", event.getMethod());
        Assertions.assertEquals("{\"a\":1}", event.getPayloadJson());
    }

    @Test
    public void eventClassificationRecognizesApprovalsAndTools() {
        HarnessEvent approval = HarnessEvent.from("session/request_permission",
            "{\"options\":[]}");
        Assertions.assertEquals(HarnessEvent.KIND_APPROVAL, approval.getKind());
        HarnessEvent tool = HarnessEvent.from("session/update",
            "{\"update\":{\"sessionUpdate\":\"tool_call\",\"title\":\"shell\"}}");
        Assertions.assertEquals(HarnessEvent.KIND_TOOL, tool.getKind());
    }
}
