package com.tetherolide.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Rule management API: bounded views, validation, protected defaults and audit. */
public class PermissionManagementTest {

    @TempDir
    Path workspace;

    @Test
    public void denyDefaultsCannotBeRemoved() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule keyRule = findDefault(engine, ".key");
        assertNotNull(keyRule);
        assertEquals(PermissionOutcome.DENY, keyRule.getEffect());

        String problem = engine.removeUserRule(keyRule.getId());

        assertNotNull(problem);
        assertTrue(engine.isBuiltInRule(findDefault(engine, ".key")));
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request("read", "notes.txt", ".key"))
                .getOutcome());
    }

    @Test
    public void credentialWorkspaceAndMcpProtectionsSurviveClearingRules() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        engine.clearRules();

        PermissionRequest credential = request("read", "config/.env", "");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(credential).getOutcome());

        PermissionRequest outside = request("read", "notes.txt", "");
        outside.setOutsideWorkspace(true);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(outside).getOutcome());

        PermissionRequest mcp = request("read", "notes.txt", "");
        mcp.setTool("mcp:weather");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(mcp).getOutcome());
    }

    @Test
    public void invalidRulesAreRejected() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();

        PermissionRule everything = new PermissionRule();
        everything.setEffect(PermissionOutcome.ALLOW);
        assertNotNull(engine.addUserRule(everything));

        PermissionRule credentialAllow = new PermissionRule();
        credentialAllow.setEffect(PermissionOutcome.ALLOW);
        credentialAllow.setOperation("read");
        credentialAllow.setPathPattern("home/.ssh/id_rsa");
        assertNotNull(engine.addUserRule(credentialAllow));

        PermissionRule traversal = new PermissionRule();
        traversal.setEffect(PermissionOutcome.ASK);
        traversal.setOperation("read");
        traversal.setPathPattern("../outside.txt");
        assertNotNull(engine.addUserRule(traversal));

        PermissionRule hugePriority = new PermissionRule();
        hugePriority.setEffect(PermissionOutcome.ASK);
        hugePriority.setOperation("read");
        hugePriority.setPriority(5000);
        assertNotNull(engine.addUserRule(hugePriority));
        assertNotNull(engine.addUserRule(null));
    }

    @Test
    public void userRuleRoundTripsThroughEngine() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule rule = new PermissionRule();
        rule.setEffect(PermissionOutcome.ALLOW);
        rule.setTool("native");
        rule.setOperation("write");
        rule.setPathPattern("src/*");
        rule.setPriority(25);

        assertNull(engine.addUserRule(rule));
        List<PermissionRule> userRules = engine.getUserRules();
        assertEquals(1, userRules.size());
        assertEquals(25, userRules.get(0).getPriority());
        assertEquals(PermissionOutcome.ALLOW,
                engine.evaluate(request("write", "src/Main.java", "")).getOutcome());

        assertNull(engine.removeUserRule(userRules.get(0).getId()));
        assertTrue(engine.getUserRules().isEmpty());
    }

    @Test
    public void resetRestoresDefaultsAfterClearing() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        engine.clearRules();
        assertEquals(PermissionOutcome.ASK, engine.evaluate(request("read", "notes.txt", ""))
                .getOutcome());

        engine.resetToDefaults();

        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("read", "notes.txt", ""))
                .getOutcome());
        assertTrue(engine.getActiveRules().size() > 0);
    }

    @Test
    public void activeRuleViewIsBounded() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        for (int index = 0; index < DefaultPermissionEngine.MAX_VIEW_RULES + 50; index++) {
            PermissionRule rule = new PermissionRule();
            rule.setEffect(PermissionOutcome.ASK);
            rule.setOperation("custom" + index);
            rule.setPriority(index);
            engine.addRule(rule);
        }

        List<PermissionRule> active = engine.getActiveRules();

        assertEquals(DefaultPermissionEngine.MAX_VIEW_RULES, active.size());
        assertEquals(PermissionOutcome.DENY, active.get(0).getEffect());
    }

    @Test
    public void auditViewerIsBoundedAndRecordsNoSecretText() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionDecision decision = engine.evaluate(request("read", "notes.txt", ""));
        for (int index = 0; index < DefaultPermissionEngine.MAX_MEMORY_AUDIT + 20; index++) {
            engine.record(request("read", "notes.txt", ""), decision);
        }
        PermissionRequest secret = request("read", "home/.ssh/id_rsa", "");
        secret.setCommand("password=hunter2");
        engine.record(secret, engine.evaluate(secret));

        List<String> recent = engine.recentAudit(5);

        assertEquals(5, recent.size());
        List<String> all = engine.recentAudit(DefaultPermissionEngine.MAX_MEMORY_AUDIT);
        for (int index = 0; index < all.size(); index++) {
            String entry = all.get(index);
            assertFalse(entry.contains(".ssh"), entry);
            assertFalse(entry.contains("id_rsa"), entry);
            assertFalse(entry.contains("hunter2"), entry);
        }
    }

    private PermissionRule findDefault(DefaultPermissionEngine engine, String fileType) {
        List<PermissionRule> rules = engine.getActiveRules();
        for (int index = 0; index < rules.size(); index++) {
            if (fileType.equals(rules.get(index).getFileType())) {
                return rules.get(index);
            }
        }
        return null;
    }

    private PermissionRequest request(String operation, String path, String fileType) {
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace(this.workspace.toString());
        request.setTool("native");
        request.setOperation(operation);
        request.setPath(path);
        request.setFileType(fileType);
        return request;
    }
}
