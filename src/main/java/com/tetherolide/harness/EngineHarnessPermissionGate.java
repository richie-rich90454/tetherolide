package com.tetherolide.harness;

import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;

/**
 * Gate backed by the Tetherolide permission engine. It fails closed when no
 * engine is configured and records every decision in the engine's audit trail.
 */
public final class EngineHarnessPermissionGate implements HarnessPermissionGate {

    private final PermissionEngine engine;

    public EngineHarnessPermissionGate(PermissionEngine engineValue) {
        this.engine = engineValue;
    }

    public HarnessPermissionDecision check(HarnessPermissionRequest request) {
        if (request == null) {
            return HarnessPermissionDecision.deny("deny: no harness request was supplied");
        }
        if (this.engine == null) {
            return HarnessPermissionDecision.deny("deny: no permission engine is configured");
        }
        PermissionRequest policyRequest = new PermissionRequest();
        policyRequest.setHarnessId(request.getHarnessId());
        policyRequest.setWorkspace(request.getWorkspace());
        policyRequest.setTool(request.getTool());
        policyRequest.setOperation(request.getOperation());
        policyRequest.setCommand(request.getCommand());
        policyRequest.setPath(request.getPath());
        // External harness output is untrusted by definition.
        policyRequest.setUntrustedContent(true);
        PermissionDecision decision = this.engine.evaluate(policyRequest);
        this.engine.record(policyRequest, decision);
        PermissionOutcome outcome = decision.getOutcome();
        String reason = decision.getReason();
        if (outcome == PermissionOutcome.ALLOW
                || outcome == PermissionOutcome.ALLOW_ONCE
                || outcome == PermissionOutcome.ALLOW_WITHIN_SCOPE) {
            return new HarnessPermissionDecision(HarnessPermissionDecision.OUTCOME_ALLOW,
                reason, outcome.name());
        }
        if (outcome == PermissionOutcome.DENY) {
            return new HarnessPermissionDecision(HarnessPermissionDecision.OUTCOME_DENY,
                reason, outcome.name());
        }
        if (request.isApproved()) {
            return new HarnessPermissionDecision(HarnessPermissionDecision.OUTCOME_ALLOW,
                "approved: " + reason, outcome.name());
        }
        return new HarnessPermissionDecision(HarnessPermissionDecision.OUTCOME_ASK,
            reason, outcome.name());
    }
}
