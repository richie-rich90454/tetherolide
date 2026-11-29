package com.tetherolide.agent.subagent;

import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.PermissionRule;
import java.util.ArrayList;
import java.util.List;

/** Allow-all permission engine that keeps the agent id of every request. */
class RecordingPermissionEngine implements PermissionEngine {

    private final ArrayList<String> agentIds = new ArrayList<String>();

    public synchronized PermissionDecision evaluate(PermissionRequest request) {
        agentIds.add(request.getAgentId());
        return new PermissionDecision(PermissionOutcome.ALLOW, "test allow");
    }

    public void record(PermissionRequest request, PermissionDecision decision) {
    }

    public void addRule(PermissionRule rule) {
    }

    public void clearRules() {
        synchronized (this) {
            agentIds.clear();
        }
    }

    synchronized int count() {
        return agentIds.size();
    }

    synchronized List<String> agentIds() {
        return new ArrayList<String>(agentIds);
    }
}
