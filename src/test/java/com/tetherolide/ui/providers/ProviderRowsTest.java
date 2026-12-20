package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Pure helper behavior for provider rows, model columns and form validation. */
public final class ProviderRowsTest {

    @Test
    public void authenticationLabelsCoverEveryStoredMode() {
        Assertions.assertEquals("API key", ProviderRows.authLabel("api-key"));
        Assertions.assertEquals("OAuth (PKCE)",
            ProviderRows.authLabel("oauth-authorization-code-pkce"));
        Assertions.assertEquals("Device code", ProviderRows.authLabel("device-code"));
        Assertions.assertEquals("No authentication", ProviderRows.authLabel("none"));
        Assertions.assertEquals("No authentication", ProviderRows.authLabel(null));
        Assertions.assertEquals("custom", ProviderRows.authLabel("custom"));
    }

    @Test
    public void stateLineReportsAuthModeCountAndFailure() {
        ProviderAccount account = new ProviderAccount();
        account.setAuthType("api-key");
        Assertions.assertEquals("API key - 3 models",
            ProviderRows.stateLine(account, 3));
        account.setLastErrorKind("RATE_LIMIT");
        Assertions.assertEquals("API key - 3 models - rate limit",
            ProviderRows.stateLine(account, 3));
        account.setLastErrorKind("");
        account.setLastSuccessAt(1000L);
        Assertions.assertEquals("API key - 3 models - ok",
            ProviderRows.stateLine(account, 3));
        account.setLastSuccessAt(0L);
        Assertions.assertEquals("API key - models unknown",
            ProviderRows.stateLine(account, -1));
    }

    @Test
    public void healthLineIsCredentialFreeAndHonest() {
        ProviderAccount account = new ProviderAccount();
        Assertions.assertEquals("Health not checked",
            ProviderRows.healthLine(account, ProviderHealth.unknown("Not checked yet", 0)));
        Assertions.assertEquals("Healthy",
            ProviderRows.healthLine(account, ProviderHealth.healthy(0)));
        Assertions.assertTrue(ProviderRows.healthLine(account,
            ProviderHealth.unhealthy("connection refused", 0)).startsWith("Unhealthy: "));
        account.setQuotaNote("Quota resets at noon");
        Assertions.assertTrue(ProviderRows.healthLine(account,
            ProviderHealth.healthy(0)).endsWith("Quota resets at noon"));
        Assertions.assertTrue(ProviderRows.hasProblem(account) == false);
        account.setAuthErrorKind("rejected");
        Assertions.assertTrue(ProviderRows.hasProblem(account));
    }

    @Test
    public void capabilityAndContextColumnsSummarizeTheDescriptor() {
        ModelDescriptor model = new ModelDescriptor();
        Assertions.assertEquals("text", ProviderRows.capabilityText(model));
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setTools(true);
        capabilities.setVision(true);
        capabilities.setReasoningKnown(true);
        model.setCapabilities(capabilities);
        Assertions.assertEquals("tools, vision", ProviderRows.capabilityText(model));

        Assertions.assertEquals("unknown", ProviderRows.contextText(0));
        Assertions.assertEquals("512", ProviderRows.contextText(512));
        Assertions.assertEquals("128k", ProviderRows.contextText(128000));
        Assertions.assertEquals("2M", ProviderRows.contextText(2000000));

        Assertions.assertEquals("Available", ProviderRows.availabilityText(model));
        model.setAvailabilityStatus("unavailable");
        Assertions.assertEquals("Unavailable", ProviderRows.availabilityText(model));
        model.setAvailabilityStatus("degraded");
        Assertions.assertEquals("Degraded", ProviderRows.availabilityText(model));
    }

    @Test
    public void searchMatchesIdCapabilitiesAndAvailability() {
        ModelDescriptor model = new ModelDescriptor();
        model.setId("gpt-vision-large");
        model.setProviderId("openai");
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setVision(true);
        model.setCapabilities(capabilities);
        Assertions.assertTrue(ProviderRows.matches(model, ""));
        Assertions.assertTrue(ProviderRows.matches(model, "VISION"));
        Assertions.assertTrue(ProviderRows.matches(model, "openai"));
        Assertions.assertTrue(ProviderRows.matches(model, "available"));
        Assertions.assertFalse(ProviderRows.matches(model, "audio"));
        Assertions.assertFalse(ProviderRows.matches(null, "anything"));
    }

    @Test
    public void validationRequiresProviderAndTheFieldsOfTheChosenMode() {
        Assertions.assertEquals("Choose a provider first.",
            ProviderRows.validationMessage(null, "", "api-key", "", "", "", ""));
        Assertions.assertEquals("The endpoint must start with http:// or https://.",
            ProviderRows.validationMessage("ollama", "localhost:11434", "api-key",
                "", "", "", ""));
        Assertions.assertEquals("",
            ProviderRows.validationMessage("ollama", "http://localhost:11434", "api-key",
                "", "", "", ""));
        Assertions.assertEquals("Enter the authorization URL from the provider documentation.",
            ProviderRows.validationMessage("custom", "", "oauth-authorization-code-pkce",
                "", "", "", ""));
        Assertions.assertEquals("Enter the token URL from the provider documentation.",
            ProviderRows.validationMessage("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "", "", ""));
        Assertions.assertEquals("Enter the client ID.",
            ProviderRows.validationMessage("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "https://example.test/token", "", ""));
        Assertions.assertEquals("Enter the redirect URI.",
            ProviderRows.validationMessage("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "https://example.test/token", "client", ""));
        Assertions.assertEquals("",
            ProviderRows.validationMessage("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "https://example.test/token", "client",
                "http://localhost/callback"));
        Assertions.assertEquals("",
            ProviderRows.validationMessage("custom", "", "device-code",
                "https://example.test/authorize", "https://example.test/token", "client", ""));
        Assertions.assertEquals("",
            ProviderRows.validationMessage("custom", "", "device-code",
                "", "https://example.test/token", "client", ""));
        Assertions.assertTrue(ProviderRows.isOAuthMode("device-code"));
        Assertions.assertFalse(ProviderRows.isOAuthMode("api-key"));
    }

    @Test
    public void errorLabelsAndTimestampsStayShort() {
        Assertions.assertEquals("", ProviderRows.errorLabel(""));
        Assertions.assertEquals("authentication", ProviderRows.errorLabel("AUTH"));
        Assertions.assertEquals("authentication", ProviderRows.errorLabel("rejected"));
        Assertions.assertEquals("rate limit", ProviderRows.errorLabel("RATE_LIMIT"));
        Assertions.assertEquals("missing credentials",
            ProviderRows.errorLabel("missing-credentials"));
        Assertions.assertEquals("unavailable", ProviderRows.errorLabel("network"));
        Assertions.assertEquals("", ProviderRows.timestamp(0));
        Assertions.assertTrue(ProviderRows.timestamp(1700000000000L).startsWith("2023-"));
    }
}
