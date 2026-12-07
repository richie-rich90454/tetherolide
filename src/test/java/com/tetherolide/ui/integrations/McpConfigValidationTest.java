package com.tetherolide.ui.integrations;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** MCP dialog validation, tested without starting JavaFX. */
public final class McpConfigValidationTest {

    @Test
    public void requiresAnId() {
        Assertions.assertEquals("Enter a server id.",
            IntegrationsView.mcpConfigProblem("  ", "stdio", "node", "", true));
    }

    @Test
    public void rejectsUnsafeIds() {
        Assertions.assertNotNull(IntegrationsView.mcpConfigProblem(
            "bad id", "stdio", "node", "", true));
        StringBuilder longId = new StringBuilder();
        for (int index = 0; index < 65; index++) {
            longId.append('a');
        }
        Assertions.assertNotNull(IntegrationsView.mcpConfigProblem(
            longId.toString(), "stdio", "node", "", true));
    }

    @Test
    public void requiresACommandForStdio() {
        Assertions.assertEquals("Enter a command for stdio transport.",
            IntegrationsView.mcpConfigProblem("tools", "stdio", "  ", "", true));
    }

    @Test
    public void requiresAnEndpointForHttpAndSse() {
        Assertions.assertEquals("Enter an endpoint for http transport.",
            IntegrationsView.mcpConfigProblem("tools", "http", "", "", true));
        Assertions.assertEquals("Enter an endpoint for sse transport.",
            IntegrationsView.mcpConfigProblem("tools", "sse", "", "", true));
    }

    @Test
    public void requiresExplicitTrust() {
        Assertions.assertEquals("Acknowledge trust before saving this server.",
            IntegrationsView.mcpConfigProblem("tools", "stdio", "node", "", false));
    }

    @Test
    public void acceptsValidStdioAndRemoteEntries() {
        Assertions.assertNull(IntegrationsView.mcpConfigProblem(
            "local_tools", "stdio", "node", "", true));
        Assertions.assertNull(IntegrationsView.mcpConfigProblem(
            "remote-1", "http", "", "https://example.test/mcp", true));
    }
}
