package com.tetherolide.harness;

/** Optional capability: report what an adapter knows about a live session. */
public interface InspectableHarness {

    HarnessSessionInfo inspectSession(String sessionId) throws Exception;
}
