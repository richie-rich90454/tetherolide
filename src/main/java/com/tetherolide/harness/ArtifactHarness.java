package com.tetherolide.harness;

import java.util.List;

/** Optional capability: retrieve files or other outputs produced by a session. */
public interface ArtifactHarness {

    List<HarnessArtifact> artifacts(String sessionId) throws Exception;
}
