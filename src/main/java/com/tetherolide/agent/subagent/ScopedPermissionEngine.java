package com.tetherolide.agent.subagent;

import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.PermissionRule;

/** Stamps child tool requests with the parent agent id before policy evaluation. */
public class ScopedPermissionEngine implements PermissionEngine {

    private final PermissionEngine delegate;
    private final String parentAgentId;

    public ScopedPermissionEngine(PermissionEngine delegateValue, String parentAgentIdValue) {
        this.delegate = delegateValue;
        this.parentAgentId = parentAgentIdValue == null ? "" : parentAgentIdValue;
    }

    public PermissionDecision evaluate(PermissionRequest request) {
        stamp(request);
        if (delegate == null) {
            return new PermissionDecision(PermissionOutcome.DENY, "no permission engine");
        }
        return delegate.evaluate(request);
    }

    public void record(PermissionRequest request, PermissionDecision decision) {
        stamp(request);
        if (delegate != null) {
            delegate.record(request, decision);
        }
    }

    public void addRule(PermissionRule rule) {
        if (delegate != null) {
            delegate.addRule(rule);
        }
    }

    public void clearRules() {
        if (delegate != null) {
            delegate.clearRules();
        }
    }

    private void stamp(PermissionRequest request) {
        if (request != null) {
            request.setAgentId(parentAgentId);
        }
    }
}
