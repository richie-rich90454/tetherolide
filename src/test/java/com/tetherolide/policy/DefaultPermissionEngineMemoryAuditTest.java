package com.tetherolide.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Guards the in-memory audit trail against unbounded growth. */
public class DefaultPermissionEngineMemoryAuditTest {

    @Test
    public void memoryAuditKeepsOnlyTheMostRecentEntries() {
        DefaultPermissionEngine engine = new DefaultPermissionEngine();
        PermissionRequest request = new PermissionRequest();
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setOperation("read");
        request.setPath("notes.txt");
        PermissionDecision decision = engine.evaluate(request);
        int total = DefaultPermissionEngine.MAX_MEMORY_AUDIT + 50;
        for (int index = 0; index < total; index++) {
            request.setTool("tool" + index);
            engine.record(request, decision);
        }

        List<String> trail = engine.auditTrail();
        assertEquals(DefaultPermissionEngine.MAX_MEMORY_AUDIT, trail.size());
        assertFalse(trail.get(0).contains("\"tool\":\"tool0\""), trail.get(0));
        assertTrue(trail.get(trail.size() - 1).contains("\"tool\":\"tool" + (total - 1) + "\""),
                trail.get(trail.size() - 1));
    }
}
