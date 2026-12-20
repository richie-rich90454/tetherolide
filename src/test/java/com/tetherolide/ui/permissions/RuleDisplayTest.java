package com.tetherolide.ui.permissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.policy.PermissionRule;
import org.junit.jupiter.api.Test;

/** Unit tests for the short rule scope shown in the permission table. */
class RuleDisplayTest {

    @Test
    void wildcardOnlyRulesShowAny() {
        assertEquals("any", RuleDisplay.scope(new PermissionRule()));
        assertEquals("", RuleDisplay.scope(null));
    }

    @Test
    void explicitDimensionsAreListed() {
        PermissionRule rule = new PermissionRule();
        rule.setPathPattern("src/*");
        rule.setCommandPattern("git status");
        rule.setWorkspace("/work/app");

        String scope = RuleDisplay.scope(rule);

        assertTrue(scope.contains("path=src/*"));
        assertTrue(scope.contains("command=git status"));
        assertTrue(scope.contains("workspace=/work/app"));
    }
}
