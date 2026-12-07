package com.tetherolide.harness;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The Claude harness must not leak the parent process environment to its child. */
public final class HarnessEnvironmentTest {

    @Test
    public void childEnvironmentKeepsOnlyTheAllowList() {
        Map<String, String> environment = new HashMap<String, String>();
        environment.put("AWS_SECRET_ACCESS_KEY", "leaked");
        environment.put("ANTHROPIC_API_KEY", "leaked");
        ClaudeCodeHarnessAdapter.copyAllowedEnvironment(environment);
        Assertions.assertFalse(environment.containsKey("AWS_SECRET_ACCESS_KEY"));
        Assertions.assertFalse(environment.containsKey("ANTHROPIC_API_KEY"));
        for (String name : environment.keySet()) {
            boolean allowed = "PATH".equals(name) || "SYSTEMROOT".equals(name)
                || "TEMP".equals(name);
            Assertions.assertTrue(allowed, "unexpected inherited variable: " + name);
        }
    }
}
