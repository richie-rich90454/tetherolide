package com.tetherolide.policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Matching for every policy dimension, deny precedence and the two new guards. */
public class PermissionDimensionsTest {

    @TempDir
    Path workspace;

    @Test
    public void projectDimensionMatches() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule rule = new PermissionRule();
        rule.setEffect(PermissionOutcome.ALLOW);
        rule.setOperation("write");
        rule.setProject("payments");
        engine.addRule(rule);

        PermissionRequest inside = request("write", "src/a.txt");
        inside.setProject("payments");
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(inside).getOutcome());

        PermissionRequest other = request("write", "src/a.txt");
        other.setProject("billing");
        assertEquals(PermissionOutcome.ASK, engine.evaluate(other).getOutcome());
    }

    @Test
    public void fileTypeDimensionMatchesAndDefaultsApply() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule rule = new PermissionRule();
        rule.setEffect(PermissionOutcome.ALLOW);
        rule.setOperation("write");
        rule.setFileType(".md");
        engine.addRule(rule);

        PermissionRequest markdown = request("write", "docs/a.md");
        markdown.setFileType(".md");
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(markdown).getOutcome());

        PermissionRequest text = request("write", "docs/a.txt");
        text.setFileType(".txt");
        assertEquals(PermissionOutcome.ASK, engine.evaluate(text).getOutcome());

        PermissionRequest script = request("read", "run.sh");
        script.setFileType(".sh");
        assertEquals(PermissionOutcome.ASK, engine.evaluate(script).getOutcome());

        PermissionRequest key = request("read", "server.pem");
        key.setFileType(".pem");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(key).getOutcome());
    }

    @Test
    public void mcpServerAndMcpToolDimensionsAreTrustedOnlyWhenExplicit() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = request("read", "notes.txt");
        request.setMcpServer("filesystem");
        request.setMcpTool("read_file");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());

        // A wildcard allow rule is not explicit MCP trust.
        PermissionRule wildcard = new PermissionRule();
        wildcard.setEffect(PermissionOutcome.ALLOW);
        engine.addRule(wildcard);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());

        PermissionRule wrongTool = new PermissionRule();
        wrongTool.setEffect(PermissionOutcome.ALLOW);
        wrongTool.setMcpTool("delete_file");
        engine.addRule(wrongTool);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());

        PermissionRule serverTrust = new PermissionRule();
        serverTrust.setEffect(PermissionOutcome.ALLOW);
        serverTrust.setMcpServer("filesystem");
        serverTrust.setMcpTool("read_file");
        engine.addRule(serverTrust);
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request).getOutcome());
    }

    @Test
    public void declaredResourceUseAboveTheDefaultBoundEscalatesToAsk() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();

        PermissionRequest large = request("read", "notes.txt");
        large.setEstimatedTokens(DefaultPermissionEngine.DEFAULT_MAX_ESTIMATED_TOKENS + 1L);
        PermissionDecision decision = engine.evaluate(large);
        assertEquals(PermissionOutcome.ASK, decision.getOutcome());
        assertTrue(decision.getReason().contains("resource"), decision.getReason());

        PermissionRequest small = request("read", "notes.txt");
        small.setEstimatedTokens(10L);
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(small).getOutcome());

        // An undeclared estimate is unknown, not zero: it cannot trigger or satisfy a bound.
        PermissionRequest unknown = request("read", "notes.txt");
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(unknown).getOutcome());
    }

    @Test
    public void resourceDenyRuleBeatsAnAllow() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule deny = new PermissionRule();
        deny.setEffect(PermissionOutcome.DENY);
        deny.setMaxEstimatedBytes(100L);
        engine.addRule(deny);

        PermissionRequest request = request("read", "notes.txt");
        request.setEstimatedBytes(1000L);
        PermissionDecision decision = engine.evaluate(request);
        assertEquals(PermissionOutcome.DENY, decision.getOutcome());
        assertTrue(decision.getReason().contains("bytes"), decision.getReason());
    }

    @Test
    public void processCountBoundIsMatched() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule deny = new PermissionRule();
        deny.setEffect(PermissionOutcome.DENY);
        deny.setMaxProcessCount(2);
        engine.addRule(deny);

        PermissionRequest request = request("execute", "");
        request.setProcessCount(5);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());

        PermissionRequest within = request("execute", "");
        within.setProcessCount(2);
        assertEquals(PermissionOutcome.ASK, engine.evaluate(within).getOutcome());
    }

    @Test
    public void denyBeatsAllowAcrossNewDimensions() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule deny = new PermissionRule();
        deny.setEffect(PermissionOutcome.DENY);
        deny.setProject("payments");
        engine.addRule(deny);
        PermissionRule allow = new PermissionRule();
        allow.setEffect(PermissionOutcome.ALLOW);
        allow.setProject("payments");
        allow.setPriority(100);
        engine.addRule(allow);

        PermissionRequest request = request("read", "notes.txt");
        request.setProject("payments");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(request).getOutcome());
    }

    @Test
    public void riskyOperationAfterUntrustedContentEscalatesButReadDoesNot() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule allowExecute = new PermissionRule();
        allowExecute.setEffect(PermissionOutcome.ALLOW);
        allowExecute.setOperation("execute");
        allowExecute.setPriority(100);
        engine.addRule(allowExecute);

        PermissionRequest executing = request("execute", "");
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(executing).getOutcome());
        executing.setUntrustedContent(true);
        PermissionDecision escalated = engine.evaluate(executing);
        assertEquals(PermissionOutcome.ASK, escalated.getOutcome());
        assertTrue(escalated.getReason().contains("untrusted"), escalated.getReason());

        PermissionRequest reading = request("read", "notes.txt");
        reading.setUntrustedContent(true);
        PermissionDecision decision = engine.evaluate(reading);
        assertEquals(PermissionOutcome.ALLOW, decision.getOutcome());
        assertTrue(decision.getReason().contains("[untrusted-content origin]"),
                decision.getReason());
    }

    @Test
    public void newDimensionsStillHonorCredentialAndWorkspaceDenies() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();

        PermissionRequest credentialServer = request("read", "notes.txt");
        credentialServer.setMcpServer("credentials");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(credentialServer).getOutcome());

        PermissionRequest credentialType = request("read", "notes.txt");
        credentialType.setFileType("api_key");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(credentialType).getOutcome());

        PermissionRequest credentialProject = request("read", "notes.txt");
        credentialProject.setProject(".ssh");
        assertEquals(PermissionOutcome.DENY, engine.evaluate(credentialProject).getOutcome());

        PermissionRule allow = new PermissionRule();
        allow.setEffect(PermissionOutcome.ALLOW);
        allow.setProject("payments");
        engine.addRule(allow);
        PermissionRequest outside = request("read", "notes.txt");
        outside.setProject("payments");
        outside.setOutsideWorkspace(true);
        assertEquals(PermissionOutcome.DENY, engine.evaluate(outside).getOutcome());
    }

    @Test
    public void missingDimensionsAreWildcardsForMatching() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRule rule = new PermissionRule();
        rule.setEffect(PermissionOutcome.ALLOW);
        rule.setOperation("inspect");
        engine.addRule(rule);
        // No project, file type, MCP or resource values are set on the request.
        assertEquals(PermissionOutcome.ALLOW, engine.evaluate(request("inspect", "notes.txt")).getOutcome());
    }

    private PermissionRequest request(String operation, String path) {
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace(workspace.toString());
        request.setTool("native");
        request.setOperation(operation);
        request.setPath(path);
        return request;
    }
}
