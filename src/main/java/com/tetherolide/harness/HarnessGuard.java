package com.tetherolide.harness;

/**
 * Shared enforcement helper for external adapters: consults the permission
 * gate before an action and tracks the session's resource use.
 */
public final class HarnessGuard {

    private final String harnessId;
    private volatile HarnessPermissionGate permissionGate;
    private volatile HarnessResourceMonitor resourceMonitor;

    public HarnessGuard(String harnessIdValue) {
        this.harnessId = harnessIdValue == null ? "" : harnessIdValue;
    }

    public void setPermissionGate(HarnessPermissionGate gate) {
        this.permissionGate = gate;
    }

    public void setResourceMonitor(HarnessResourceMonitor monitor) {
        this.resourceMonitor = monitor;
    }

    public HarnessPermissionGate getPermissionGate() {
        return permissionGate;
    }

    public HarnessResourceMonitor getResourceMonitor() {
        return resourceMonitor;
    }

    /**
     * Decides one event. With no gate installed the legacy behavior is kept;
     * a configured gate is always enforced.
     */
    public HarnessPermissionDecision check(HarnessEvent event, String sessionId,
            String workspace, boolean approved) {
        HarnessPermissionRequest request = HarnessPermissionRequest.fromEvent(
            harnessId, sessionId, workspace, event, approved);
        return checkRequest(request);
    }

    /** Decides an already-built request, failing closed on a null decision. */
    public HarnessPermissionDecision checkRequest(HarnessPermissionRequest request) {
        HarnessPermissionGate gate = permissionGate;
        if (gate == null) {
            return HarnessPermissionDecision.allow("no permission gate configured");
        }
        HarnessPermissionDecision decision = gate.check(request);
        return decision == null ? HarnessPermissionDecision.deny(
            "deny: the permission gate returned no decision") : decision;
    }

    public void start(String sessionId, HarnessSessionControl control) {
        HarnessResourceMonitor monitor = resourceMonitor;
        if (monitor == null || control == null) {
            return;
        }
        if (monitor.startSession(sessionId)) {
            monitor.watch(sessionId, control);
        }
    }

    public void stop(String sessionId) {
        HarnessResourceMonitor monitor = resourceMonitor;
        if (monitor != null) {
            monitor.stopSession(sessionId);
        }
    }

    public void recordEvent(String sessionId, String payload) {
        HarnessResourceMonitor monitor = resourceMonitor;
        if (monitor == null) {
            return;
        }
        monitor.recordEvent(sessionId, payload == null ? 0 : payload.length());
    }

    public void recordCpu(String sessionId, long cpuMillis) {
        HarnessResourceMonitor monitor = resourceMonitor;
        if (monitor != null) {
            monitor.recordCpu(sessionId, cpuMillis);
        }
    }
}
