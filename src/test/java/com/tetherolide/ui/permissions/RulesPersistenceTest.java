package com.tetherolide.ui.permissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRule;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Round-trip tests for the settings format that stores user rules. */
public class RulesPersistenceTest {

    @Test
    public void multipleRulesSurviveTheSettingRoundTrip() {
        PermissionRule first = new PermissionRule();
        first.setEffect(PermissionOutcome.ALLOW);
        first.setOperation("read");
        first.setPathPattern("src/*");
        PermissionRule second = new PermissionRule();
        second.setEffect(PermissionOutcome.DENY);
        second.setTool("mcp:weather");
        second.setCommandPattern("line one\nline two\tend");
        List<PermissionRule> rules = new ArrayList<PermissionRule>();
        rules.add(first);
        rules.add(second);

        List<PermissionRule> decoded = RulesPersistence.decodeRules(
                RulesPersistence.encodeRules(rules));

        assertEquals(2, decoded.size());
        assertEquals(PermissionOutcome.ALLOW, decoded.get(0).getEffect());
        assertEquals("src/*", decoded.get(0).getPathPattern());
        assertEquals("mcp:weather", decoded.get(1).getTool());
        assertEquals("line one\nline two\tend", decoded.get(1).getCommandPattern());
    }

    @Test
    public void malformedLinesAreSkipped() {
        List<PermissionRule> decoded = RulesPersistence.decodeRules(
                "not a rule\n" + new PermissionRule().encode() + "\n");

        assertEquals(1, decoded.size());
    }

    @Test
    public void emptyValueDecodesToNoRules() {
        assertTrue(RulesPersistence.decodeRules(null).isEmpty());
        assertTrue(RulesPersistence.decodeRules("").isEmpty());
        assertEquals("", RulesPersistence.encodeRules(null));
    }
}
