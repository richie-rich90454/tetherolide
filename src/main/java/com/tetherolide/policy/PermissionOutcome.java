package com.tetherolide.policy;

/** Outcomes returned by the permission engine. */
public enum PermissionOutcome {
    ALLOW,
    ASK,
    DENY,
    ALLOW_ONCE,
    ALLOW_WITHIN_SCOPE
}
