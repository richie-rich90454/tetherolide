package com.tetherolide.diagnostics;

import java.util.List;

/**
 * Supplies live service counts that Diagnostics cannot read on its own.
 *
 * <p>Detail methods are optional: the default returns an "unknown" value so an
 * older composition root still compiles and the view shows an honest marker
 * instead of a fabricated zero.</p>
 */
public interface DiagnosticsSources {

    int activeStreamCount();

    int providerAccountCount();

    int discoveredModelCount();

    int pluginCount();

    int registeredToolCount();

    long storageBytes();

    int schemaVersionCount();

    /** One sanitized line per provider account, or null when unavailable. */
    default List<String> providerHealthLines() {
        return null;
    }

    /** Plugins that loaded and passed integrity checks, or -1 when unknown. */
    default int pluginRegisteredCount() {
        return DiagnosticsSnapshot.UNKNOWN_COUNT;
    }

    /** Plugins whose process or transport started, or -1 when unknown. */
    default int pluginStartedCount() {
        return DiagnosticsSnapshot.UNKNOWN_COUNT;
    }

    /** Plugins that failed to load or start, or -1 when unknown. */
    default int pluginFailedCount() {
        return DiagnosticsSnapshot.UNKNOWN_COUNT;
    }

    /** "healthy", "degraded" or similar; empty when no index source is wired. */
    default String searchIndexStatus() {
        return "";
    }

    /** Indexed document count, or -1 when unknown. */
    default long searchDocumentCount() {
        return -1L;
    }

    /** "AES (key from ...)" or "not configured"; empty when no source is wired. */
    default String databaseEncryptionStatus() {
        return "";
    }
}
