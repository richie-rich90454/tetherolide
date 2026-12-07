package com.tetherolide.diagnostics;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Detail wiring, unknown markers, bounds and credential redaction in the snapshot. */
public class DiagnosticsDetailTest {

    @Test
    public void detailValuesReachTheSnapshot() {
        FakeSources sources = new FakeSources();
        sources.providerLines.add("OpenAI: healthy");
        sources.pluginRegistered = 3;
        sources.pluginStarted = 2;
        sources.pluginFailed = 1;
        sources.searchStatus = "healthy";
        sources.searchDocuments = 120L;

        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null, sources).sample();
        assertEquals(1, snapshot.getProviderHealthLines().size());
        assertEquals("OpenAI: healthy", snapshot.getProviderHealthLines().get(0));
        assertEquals("known", snapshot.getProviderHealthStatus());
        assertEquals(3, snapshot.getPluginRegisteredCount());
        assertEquals(2, snapshot.getPluginStartedCount());
        assertEquals(1, snapshot.getPluginFailedCount());
        assertEquals("healthy", snapshot.getSearchIndexStatus());
        assertEquals(120L, snapshot.getSearchDocumentCount());
    }

    @Test
    public void credentialBearingProviderLinesAreDropped() {
        FakeSources sources = new FakeSources();
        sources.providerLines.add("acct api_key=sk-live-12345");
        sources.providerLines.add("Anthropic: healthy");

        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null, sources).sample();
        assertEquals(1, snapshot.getProviderHealthLines().size());
        assertEquals("Anthropic: healthy", snapshot.getProviderHealthLines().get(0));
        assertFalse(snapshot.getProviderHealthLines().toString().contains("sk-live"));
    }

    @Test
    public void providerLinesAreBounded() {
        FakeSources sources = new FakeSources();
        for (int index = 0; index < 100; index++) {
            sources.providerLines.add("account " + index);
        }
        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null, sources).sample();
        assertEquals(32, snapshot.getProviderHealthLines().size());
    }

    @Test
    public void missingSourceIsReportedAsUnknownNotZero() {
        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null).sample();
        assertEquals("unavailable", snapshot.getProviderHealthStatus());
        assertTrue(snapshot.getProviderHealthLines().isEmpty());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getPluginRegisteredCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getPluginStartedCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getPluginFailedCount());
        assertEquals("", snapshot.getSearchIndexStatus());
        assertEquals(-1L, snapshot.getSearchDocumentCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getAgentQueuedCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getAgentRunningCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getAgentWaitingCount());
        assertEquals(DiagnosticsSnapshot.UNKNOWN_COUNT, snapshot.getAgentFailedCount());
    }

    @Test
    public void nativeMemoryIsMeasuredOrHonestlyMarked() {
        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null).sample();
        assertTrue(snapshot.getNativeMemoryBytes() >= 0L);
        assertNotNull(snapshot.getNativeMemoryStatus());
        if (snapshot.getNativeMemoryBytes() > 0L) {
            assertEquals("", snapshot.getNativeMemoryStatus());
        }
    }

    @Test
    public void failingDetailSourceDoesNotBreakTheSample() {
        FakeSources sources = new FakeSources();
        sources.throwOnProviderHealth = true;
        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null, sources).sample();
        assertEquals("unavailable", snapshot.getProviderHealthStatus());
        assertEquals(2, snapshot.getActiveStreams());
    }

    @Test
    public void providerLineListIsADefensiveCopy() {
        FakeSources sources = new FakeSources();
        sources.providerLines.add("OpenAI: healthy");
        DiagnosticsSnapshot snapshot = new Diagnostics(null, null, null, sources).sample();

        List<String> lines = snapshot.getProviderHealthLines();
        lines.clear();
        assertEquals(1, snapshot.getProviderHealthLines().size());
    }

    private static final class FakeSources implements DiagnosticsSources {

        private final List<String> providerLines = new ArrayList<String>();
        private int pluginRegistered = DiagnosticsSnapshot.UNKNOWN_COUNT;
        private int pluginStarted = DiagnosticsSnapshot.UNKNOWN_COUNT;
        private int pluginFailed = DiagnosticsSnapshot.UNKNOWN_COUNT;
        private String searchStatus = "";
        private long searchDocuments = -1L;
        private boolean throwOnProviderHealth;

        public int activeStreamCount() {
            return 2;
        }

        public int providerAccountCount() {
            return 3;
        }

        public int discoveredModelCount() {
            return 42;
        }

        public int pluginCount() {
            return 4;
        }

        public int registeredToolCount() {
            return 9;
        }

        public long storageBytes() {
            return 2048L;
        }

        public int schemaVersionCount() {
            return 7;
        }

        public List<String> providerHealthLines() {
            if (throwOnProviderHealth) {
                throw new IllegalStateException("provider registry unavailable");
            }
            return providerLines;
        }

        public int pluginRegisteredCount() {
            return pluginRegistered;
        }

        public int pluginStartedCount() {
            return pluginStarted;
        }

        public int pluginFailedCount() {
            return pluginFailed;
        }

        public String searchIndexStatus() {
            return searchStatus;
        }

        public long searchDocumentCount() {
            return searchDocuments;
        }
    }
}
