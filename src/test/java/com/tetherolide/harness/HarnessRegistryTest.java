package com.tetherolide.harness;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that external harness capabilities are reported honestly. */
public class HarnessRegistryTest {

    @Test
    public void onlyConfiguredHarnessesAreRegistered() {
        HarnessRegistry empty = new HarnessRegistry("", "", "", "");
        Assertions.assertEquals(0, empty.all().size());
        HarnessRegistry configured = new HarnessRegistry("codex", "http://127.0.0.1:1",
            "claude", "acp-agent");
        Assertions.assertEquals(4, configured.all().size());
        Assertions.assertNotNull(configured.find("codex"));
        Assertions.assertNotNull(configured.find("acp"));
    }

    @Test
    public void codexAdapterIsMarkedExperimentalAndPinned() {
        CodexHarnessAdapter adapter = new CodexHarnessAdapter("codex");
        HarnessDescriptor descriptor = adapter.descriptor();
        Assertions.assertTrue(descriptor.isExperimental());
        Assertions.assertEquals(CodexHarnessAdapter.PINNED_INTERFACE, descriptor.getVersion());
    }

    @Test
    public void descriptorsAreAvailable() {
        HarnessRegistry configured = new HarnessRegistry("codex", "", "", "");
        List<HarnessDescriptor> descriptors = configured.descriptors();
        Assertions.assertEquals(1, descriptors.size());
        Assertions.assertEquals("codex", descriptors.get(0).getId());
    }
}
