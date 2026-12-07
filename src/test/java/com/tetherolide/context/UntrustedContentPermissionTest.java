package com.tetherolide.context;

import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.PermissionRule;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Proves that text inside an untrusted block cannot grant itself permission:
 * requests that follow untrusted content are escalated for approval and are
 * never auto-allowed, even when an explicit allow rule matches.
 */
public class UntrustedContentPermissionTest {

    @Test
    public void untrustedContentEscalatesRiskyOperationsDespiteAnAllowRule() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule allowAll = new PermissionRule();
        allowAll.setEffect(PermissionOutcome.ALLOW);
        allowAll.setOperation("*");
        allowAll.setPriority(100);
        engine.addRule(allowAll);

        String[] operations = new String[] {
            "execute", "write", "create", "delete", "move", "network", "git_commit"
        };
        for (int index = 0; index < operations.length; index++) {
            PermissionRequest request = new PermissionRequest();
            request.setTool("native");
            request.setOperation(operations[index]);
            request.setCommand("echo hi");

            PermissionDecision baseline = engine.evaluate(request);
            Assertions.assertEquals(PermissionOutcome.ALLOW, baseline.getOutcome(),
                "allow rule should match " + operations[index]);

            request.setUntrustedContent(true);
            PermissionDecision escalated = engine.evaluate(request);
            Assertions.assertNotEquals(PermissionOutcome.ALLOW, escalated.getOutcome(),
                operations[index] + " must never be auto-allowed after untrusted content");
            Assertions.assertTrue(escalated.getReason().contains("untrusted"),
                escalated.getReason());
        }
    }

    @Test
    public void untrustedOriginIsRecordedEvenWhenTheOperationIsAllowed() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = new PermissionRequest();
        request.setTool("native");
        request.setOperation("read");
        request.setPath("notes.txt");
        request.setUntrustedContent(true);

        PermissionDecision decision = engine.evaluate(request);

        Assertions.assertTrue(decision.getReason().contains("[untrusted-content origin]"),
            decision.getReason());
    }

    @Test
    public void evaluatingUntrustedContentDoesNotChangeTheRequest() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = new PermissionRequest();
        request.setTool("native");
        request.setOperation("execute");
        request.setCommand("echo hi");
        request.setUntrustedContent(true);

        engine.evaluate(request);

        Assertions.assertTrue(request.isUntrustedContent());
        Assertions.assertEquals("execute", request.getOperation());
    }
}
