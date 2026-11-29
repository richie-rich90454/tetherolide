package com.tetherolide.policy;

/** Declarative, risk-based permission evaluation. */
public interface PermissionEngine {

    PermissionDecision evaluate(PermissionRequest request);

    void record(PermissionRequest request, PermissionDecision decision);

    void addRule(PermissionRule rule);

    void clearRules();
}
