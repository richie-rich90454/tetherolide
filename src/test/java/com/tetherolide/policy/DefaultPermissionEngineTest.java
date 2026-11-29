package com.tetherolide.policy;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Policy matrix, deny precedence and path boundary tests. */
public class DefaultPermissionEngineTest {

    @TempDir
    Path workspace;

    @Test
    public void defaultPolicyMatrix() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("read", "src/Main.java")).getOutcome());
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("search", "src")).getOutcome());
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("git_status", "")).getOutcome());
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("write", "src/Main.java")).getOutcome());
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("create", "new.txt")).getOutcome());
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("delete", "old.txt")).getOutcome());
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("execute", "")).getOutcome());

        PermissionRequest destructive = request("delete", "old.txt");
        destructive.setDestructive(true);
        assertEquals(PermissionOutcome.ASK, engine.evaluate(destructive).getOutcome());

        PermissionRequest outside = request("read", "outside.txt");
        outside.setOutsideWorkspace(true);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(outside).getOutcome());
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request("read", "config/.env")).getOutcome());
        assertEquals(PermissionOutcome.ASK,
                engine.evaluate(request("write", "security-policy.json")).getOutcome());
    }

    @Test
    public void untrustedMcpToolsDenyUnlessExplicitlyAllowed() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = request("read", "notes.txt");
        request.setTool("mcp:weather");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());

        PermissionRule trusted = new PermissionRule();
        trusted.setEffect(PermissionOutcome.ALLOW);
        trusted.setTool("mcp:weather");
        engine.addRule(trusted);
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request).getOutcome());
    }

    @Test
    public void denyBeatsAllowRegardlessOfPriority() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        engine.addRule(rule(PermissionOutcome.DENY, "read", -10));
        engine.addRule(rule(PermissionOutcome.ALLOW, "read", 100));
        PermissionDecision decision = engine.evaluate(request("read", "notes.txt"));
        assertEquals(PermissionOutcome.DENY, decision.getOutcome());
        assertTrue(decision.getReason().contains("rule"), decision.getReason());
    }

    @Test
    public void higherPriorityAndMoreSpecificRulesWin() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule specific = rule(PermissionOutcome.ALLOW, "write", 5);
        specific.setPathPattern("src/*");
        engine.addRule(specific);
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("write", "src/Main.java")).getOutcome());
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("write", "docs/notes.txt")).getOutcome());

        engine.clearRules();
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("read", "notes.txt")).getOutcome());
    }

    @Test
    public void rejectsTraversalAndSymlinkEscape() throws Exception {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request("read", "../outside.txt")).getOutcome());
        Path outside = workspace.getParent().resolve("outside-policy.txt");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request("read", outside.toString())).getOutcome());

        Path externalDirectory = Files.createDirectories(workspace.getParent().resolve("external-policy"));
        Files.write(externalDirectory.resolve("secret-data.txt"), "hidden".getBytes("UTF-8"));
        Path link = workspace.resolve("escape-link");
        boolean linked = false;
        try {
            Files.createSymbolicLink(link, externalDirectory);
            linked = true;
        } catch (Exception error) {
            Assumptions.assumeTrue(false, "symbolic links are not available on this machine");
        }
        Assumptions.assumeTrue(linked, "symbolic links are not available on this machine");
        assertEquals(PermissionOutcome.DENY,
                engine.evaluate(request("read", "escape-link/secret-data.txt")).getOutcome());
    }

    @Test
    public void recordAppendsToAuditTrail() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = request("read", "notes.txt");
        PermissionDecision decision = engine.evaluate(request);
        engine.record(request, decision);
        engine.record(request, decision);
        assertEquals(2, engine.auditTrail().size());
        assertTrue(engine.auditTrail().get(0).contains("read"));
    }

    private PermissionRequest request(String operation, String path) {
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace(workspace.toString());
        request.setTool("native");
        request.setOperation(operation);
        request.setPath(path);
        return request;
    }

    private PermissionRule rule(PermissionOutcome effect, String operation, int priority) {
        PermissionRule rule = new PermissionRule();
        rule.setEffect(effect);
        rule.setOperation(operation);
        rule.setPriority(priority);
        return rule;
    }
}
