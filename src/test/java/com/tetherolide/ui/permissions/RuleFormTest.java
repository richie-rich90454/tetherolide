package com.tetherolide.ui.permissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Unit tests for the compact permission rule form's pure input rules. */
class RuleFormTest {

    @Test
    void wholeNumbersAreValidPriorities() {
        assertNull(RuleForm.validatePriority("0"));
        assertNull(RuleForm.validatePriority(" 42 "));
        assertNull(RuleForm.validatePriority("-1000"));
        assertEquals(42, RuleForm.parsePriority(" 42 "));
    }

    @Test
    void blankOrFractionalPrioritiesAreRejected() {
        assertEquals(RuleForm.PRIORITY_PROBLEM, RuleForm.validatePriority(null));
        assertEquals(RuleForm.PRIORITY_PROBLEM, RuleForm.validatePriority(""));
        assertEquals(RuleForm.PRIORITY_PROBLEM, RuleForm.validatePriority("1.5"));
        assertEquals(RuleForm.PRIORITY_PROBLEM, RuleForm.validatePriority("high"));
    }

    @Test
    void emptyPatternsMeanMatchAnything() {
        assertEquals("*", RuleForm.pattern(null));
        assertEquals("*", RuleForm.pattern("   "));
        assertEquals("src/*", RuleForm.pattern("  src/*  "));
    }
}
