package com.tetherolide.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Round-trip and malformed-input tests for the stored rule format. */
public class PermissionRuleEncodingTest {

    @Test
    public void roundTripPreservesEveryDimension() {
        PermissionRule original = new PermissionRule();
        original.setEffect(PermissionOutcome.DENY);
        original.setWorkspace("repo");
        original.setProject("demo");
        original.setTool("mcp:weather");
        original.setOperation("execute");
        original.setPathPattern("src\\main\tnotes.txt");
        original.setFileType(".sh");
        original.setCommandPattern("git status\n--short");
        original.setMcpServer("weather");
        original.setMcpTool("forecast");
        original.setMaxEstimatedTokens(1000L);
        original.setMaxEstimatedBytes(2000L);
        original.setMaxProcessCount(3);
        original.setPriority(42);
        original.setEnabled(false);

        PermissionRule decoded = PermissionRule.decode(original.encode());

        assertNotNull(decoded);
        assertNotNull(decoded.getId());
        assertEquals(PermissionOutcome.DENY, decoded.getEffect());
        assertEquals("repo", decoded.getWorkspace());
        assertEquals("demo", decoded.getProject());
        assertEquals("mcp:weather", decoded.getTool());
        assertEquals("execute", decoded.getOperation());
        assertEquals("src\\main\tnotes.txt", decoded.getPathPattern());
        assertEquals(".sh", decoded.getFileType());
        assertEquals("git status\n--short", decoded.getCommandPattern());
        assertEquals("weather", decoded.getMcpServer());
        assertEquals("forecast", decoded.getMcpTool());
        assertEquals(1000L, decoded.getMaxEstimatedTokens());
        assertEquals(2000L, decoded.getMaxEstimatedBytes());
        assertEquals(3, decoded.getMaxProcessCount());
        assertEquals(42, decoded.getPriority());
        assertFalse(decoded.isEnabled());
    }

    @Test
    public void malformedTextIsRejected() {
        assertNull(PermissionRule.decode(null));
        assertNull(PermissionRule.decode(""));
        assertNull(PermissionRule.decode("ALLOW\ttoo\tfew"));
        String valid = new PermissionRule().encode();
        assertNull(PermissionRule.decode(valid.replace("ASK", "MAYBE")));
        assertNull(PermissionRule.decode(valid.replace("\t-1\t-1\t-1\t0\ttrue",
                "\tnot-a-number\t-1\t-1\t0\ttrue")));
    }

    @Test
    public void defaultRuleRoundTripsAsAsk() {
        PermissionRule decoded = PermissionRule.decode(new PermissionRule().encode());
        assertNotNull(decoded);
        assertEquals(PermissionOutcome.ASK, decoded.getEffect());
        assertTrue(decoded.isEnabled());
    }
}
