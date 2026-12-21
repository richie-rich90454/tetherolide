package com.tetherolide.ui.providers;

import com.tetherolide.domain.ProviderAccount;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Accessible account summaries and first-invalid-field mapping, without JavaFX. */
public final class ProviderAccessibilityTest {

    @Test
    public void accountSummaryNamesProviderEndpointStateAndCount() {
        ProviderAccount account = new ProviderAccount();
        account.setDisplayName("Work key");
        account.setProviderId("openai");
        account.setEndpoint("https://api.example.test");
        account.setAuthType("api-key");
        String summary = ProviderRows.accountAccessibleText(account, 2);
        Assertions.assertTrue(summary.contains("Work key"));
        Assertions.assertTrue(summary.contains("openai"));
        Assertions.assertTrue(summary.contains("https://api.example.test"));
        Assertions.assertTrue(summary.contains("API key"));
        Assertions.assertTrue(summary.contains("2 models"));
        Assertions.assertEquals("", ProviderRows.accountAccessibleText(null, 0));
    }

    @Test
    public void defaultEndpointIsNamedWhenNoneIsConfigured() {
        ProviderAccount account = new ProviderAccount();
        account.setDisplayName("Local");
        account.setProviderId("ollama");
        Assertions.assertTrue(ProviderRows
            .accountAccessibleText(account, 0).contains("default endpoint"));
    }

    @Test
    public void focusSwitchShortcutIsDocumented() {
        Assertions.assertEquals("F6", ProvidersView.FOCUS_SWITCH_SHORTCUT);
    }

    @Test
    public void firstInvalidFieldMatchesTheValidationMessage() {
        Assertions.assertEquals(ProviderRows.FIELD_PROVIDER,
            ProviderRows.firstInvalidField(null, "", "api-key", "", "", "", ""));
        Assertions.assertEquals("Choose a provider first.",
            ProviderRows.messageFor(ProviderRows.FIELD_PROVIDER));
        Assertions.assertEquals(ProviderRows.FIELD_ENDPOINT,
            ProviderRows.firstInvalidField("ollama", "localhost:11434", "api-key",
                "", "", "", ""));
        Assertions.assertEquals(ProviderRows.FIELD_AUTHORIZE_URL,
            ProviderRows.firstInvalidField("custom", "", "oauth-authorization-code-pkce",
                "", "", "", ""));
        Assertions.assertEquals(ProviderRows.FIELD_TOKEN_URL,
            ProviderRows.firstInvalidField("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "", "", ""));
        Assertions.assertEquals(ProviderRows.FIELD_CLIENT_ID,
            ProviderRows.firstInvalidField("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "https://example.test/token", "", ""));
        Assertions.assertEquals(ProviderRows.FIELD_REDIRECT_URI,
            ProviderRows.firstInvalidField("custom", "", "oauth-authorization-code-pkce",
                "https://example.test/authorize", "https://example.test/token", "client", ""));
        Assertions.assertEquals(ProviderRows.FIELD_NONE,
            ProviderRows.firstInvalidField("custom", "", "device-code",
                "", "https://example.test/token", "client", ""));
        Assertions.assertEquals("", ProviderRows.messageFor(ProviderRows.FIELD_NONE));
    }
}
