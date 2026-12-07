package com.tetherolide.harness;

/**
 * Enforces Tetherolide's own policy on an external harness before the harness
 * is allowed to run a tool or command. The external harness is never trusted to
 * obey a policy on its own.
 */
public interface HarnessPermissionGate {

    /** Decides one proposed harness action. Never returns null. */
    HarnessPermissionDecision check(HarnessPermissionRequest request);
}
