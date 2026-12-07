package com.tetherolide.harness;

/** Optional capability: an adapter accepts permission and resource enforcement. */
public interface HarnessPolicyAware {

    void setPermissionGate(HarnessPermissionGate gate);

    void setResourceMonitor(HarnessResourceMonitor monitor);
}
