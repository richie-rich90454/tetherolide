package com.tetherolide.diagnostics;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Snapshot wiring, credential sanitization and bounded error history. */
public class DiagnosticsTest {

    @Test
    public void snapshotUsesWiredSources() {
        Diagnostics diagnostics = new Diagnostics(null, null, null, new FakeSources());
        DiagnosticsSnapshot snapshot = diagnostics.sample();
        assertEquals(2, snapshot.getActiveStreams());
        assertEquals(3, snapshot.getProviderAccountCount());
        assertEquals(42, snapshot.getDiscoveredModelCount());
        assertEquals(4, snapshot.getPluginCount());
        assertEquals(9, snapshot.getRegisteredToolCount());
        assertEquals(2048L, snapshot.getStorageBytes());
        assertEquals(7, snapshot.getSchemaVersionCount());
    }

    @Test
    public void existingConstructorGivesBestEffortValuesAndSetterWiresLater() {
        Diagnostics diagnostics = new Diagnostics(null, null, null);
        assertEquals(0, diagnostics.sample().getProviderAccountCount());
        diagnostics.setSources(new FakeSources());
        assertEquals(3, diagnostics.sample().getProviderAccountCount());
    }

    @Test
    public void credentialBearingErrorsAreRejected() {
        Diagnostics diagnostics = new Diagnostics(null, null, null);
        diagnostics.recordError("Connection failed");
        diagnostics.recordError("api_key=sk-live-12345");
        diagnostics.recordError("Authorization: Bearer secret-token");
        diagnostics.recordError(null);
        diagnostics.recordError("   ");

        List<String> errors = diagnostics.recentErrors();
        assertEquals(1, errors.size());
        assertEquals("Connection failed", errors.get(0));
        DiagnosticsSnapshot snapshot = diagnostics.sample();
        assertEquals(1, snapshot.getErrorCount());
        assertEquals("Connection failed", snapshot.getLastError());
    }

    @Test
    public void errorHistoryIsBoundedAndReturnsACopy() {
        Diagnostics diagnostics = new Diagnostics(null, null, null);
        for (int index = 0; index < 25; index++) {
            diagnostics.recordError("Failure " + index);
        }

        List<String> errors = diagnostics.recentErrors();
        assertEquals(Diagnostics.ERROR_HISTORY_LIMIT, errors.size());
        assertEquals("Failure 15", errors.get(0));
        assertEquals("Failure 24", errors.get(errors.size() - 1));
        DiagnosticsSnapshot snapshot = diagnostics.sample();
        assertEquals(25, snapshot.getErrorCount());
        assertEquals("Failure 24", snapshot.getLastError());

        errors.clear();
        assertEquals(Diagnostics.ERROR_HISTORY_LIMIT, diagnostics.recentErrors().size());
    }

    private static final class FakeSources implements DiagnosticsSources {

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
    }
}
