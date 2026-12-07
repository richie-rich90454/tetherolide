package com.tetherolide.harness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Application exit must terminate process-backed harness adapters. */
class HarnessRegistryCloseTest {

    @Test
    void closeTerminatesCodexAndAcpAdapters() {
        HarnessRegistry registry = new HarnessRegistry("", "", "", "");
        RecordingCodex codex = new RecordingCodex();
        RecordingAcp acp = new RecordingAcp();
        registry.register(codex);
        registry.register(acp);
        registry.close();
        assertTrue(codex.terminated);
        assertTrue(acp.terminated);
    }

    @Test
    void closeIsQuietWithoutProcessBackedAdapters() {
        HarnessRegistry registry = new HarnessRegistry("", "", "", "");
        registry.close();
        assertFalse(registry.all().iterator().hasNext());
    }

    private static final class RecordingCodex extends CodexHarnessAdapter {

        private volatile boolean terminated;

        RecordingCodex() {
            super("codex-not-started");
        }

        public void terminate(String sessionId) {
            terminated = true;
        }
    }

    private static final class RecordingAcp extends AcpHarnessAdapter {

        private volatile boolean terminated;

        RecordingAcp() {
            super("acp-not-started", "");
        }

        public void terminate(String sessionId) {
            terminated = true;
        }
    }
}
