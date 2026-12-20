package com.tetherolide.ui.integrations;

import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginManifest;
import com.tetherolide.plugin.PluginTrustStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** State words and tones for the Integrations master list, tested without JavaFX. */
public final class IntegrationEntryStateTest {

    @Test
    public void mcpStatePutsTrustBeforeConnection() {
        McpServerConfig config = new McpServerConfig();
        config.setId("local");
        Assertions.assertEquals("Untrusted",
            IntegrationEntry.mcpState(config, connectedStatus()));
        config.setTrusted(true);
        Assertions.assertEquals("Registered", IntegrationEntry.mcpState(config, null));
        Assertions.assertEquals("Connected",
            IntegrationEntry.mcpState(config, connectedStatus()));
        Assertions.assertEquals("Failed", IntegrationEntry.mcpState(config, failedStatus()));
        Assertions.assertEquals("Unknown", IntegrationEntry.mcpState(null, null));
    }

    @Test
    public void pluginStateNamesRunningTrustAndFailure() throws Exception {
        PluginManifest manifest = PluginManifest.parse(manifestJson());
        Assertions.assertEquals("Running", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.REGISTERED,
                PluginTrustStatus.UNSIGNED), true));
        Assertions.assertEquals("Untrusted key", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.UNTRUSTED,
                PluginTrustStatus.SIGNED_UNKNOWN_KEY), false));
        Assertions.assertEquals("Invalid signature", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.INTEGRITY_FAILED,
                PluginTrustStatus.INVALID_SIGNATURE), false));
        Assertions.assertEquals("Untrusted", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.UNTRUSTED,
                PluginTrustStatus.UNSIGNED), false));
        Assertions.assertEquals("Failed", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.START_FAILED,
                PluginTrustStatus.UNSIGNED), false));
        Assertions.assertEquals("Registered", IntegrationEntry.pluginState(
            descriptor(manifest, PluginDescriptor.Status.REGISTERED,
                PluginTrustStatus.UNSIGNED), false));
    }

    @Test
    public void harnessStateFollowsAvailability() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        Assertions.assertEquals("Not configured", IntegrationEntry.harnessState(descriptor));
        descriptor.setAvailable(true);
        Assertions.assertEquals("Configured", IntegrationEntry.harnessState(descriptor));
    }

    @Test
    public void toneMarksOnlyVerifiedStatesAsSuccess() {
        Assertions.assertEquals("status-success",
            IntegrationEntry.toneFor("Connected"));
        Assertions.assertEquals("status-error", IntegrationEntry.toneFor("Failed"));
        Assertions.assertEquals("status-error",
            IntegrationEntry.toneFor("Invalid signature"));
        Assertions.assertEquals("label-muted", IntegrationEntry.toneFor("Registered"));
    }

    private static McpServerStatus connectedStatus() {
        McpServerStatus current = new McpServerStatus();
        current.setId("local");
        current.setConnected(true);
        return current;
    }

    private static McpServerStatus failedStatus() {
        McpServerStatus current = new McpServerStatus();
        current.setId("local");
        current.setConnected(false);
        current.setLastError("connection refused");
        return current;
    }

    private static PluginDescriptor descriptor(PluginManifest manifest,
            PluginDescriptor.Status status, PluginTrustStatus trust) {
        return new PluginDescriptor(manifest, status, "", trust, true, "");
    }

    private static String manifestJson() {
        StringBuilder json = new StringBuilder("{");
        json.append("\"id\":\"demo\",\"name\":\"Demo\",\"version\":\"1.0\",");
        json.append("\"protocolVersion\":\"1\",\"executable\":\"demo\",");
        json.append("\"entrypoint\":\"main\",\"publisher\":\"Acme\",");
        json.append("\"license\":\"MIT\",\"integrity\":\"");
        for (int index = 0; index < 64; index++) {
            json.append('a');
        }
        json.append("\",\"transport\":\"stdio\"}");
        return json.toString();
    }
}
