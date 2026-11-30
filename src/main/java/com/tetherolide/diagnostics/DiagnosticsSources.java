package com.tetherolide.diagnostics;

/** Supplies live service counts that Diagnostics cannot read on its own. */
public interface DiagnosticsSources {

    int activeStreamCount();

    int providerAccountCount();

    int discoveredModelCount();

    int pluginCount();

    int registeredToolCount();

    long storageBytes();

    int schemaVersionCount();
}
