package com.tetherolide.ui.providers;

import com.tetherolide.app.ProviderService;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards that the Providers form exposes only documented, locally entered OAuth flows. */
public class ProvidersViewOAuthTest {

    @Test
    public void formDeclaresDocumentedModesAndNamedWorkersOnly() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/providers/ProvidersView.java")),
            StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("\"api-key\""));
        Assertions.assertTrue(source.contains("\"oauth-authorization-code-pkce\""));
        Assertions.assertTrue(source.contains("\"device-code\""));
        Assertions.assertTrue(source.contains("Start sign-in"));
        Assertions.assertTrue(source.contains("AuthorizationCodeFlow"));
        Assertions.assertTrue(source.contains("DeviceAuthorizationFlow"));
        Assertions.assertTrue(source.contains("class ExchangeTask implements Runnable"));
        Assertions.assertTrue(source.contains("class DeviceFlowTask implements Runnable"));
        Assertions.assertTrue(source.contains("class DeviceCodePosted implements Runnable"));
        Assertions.assertTrue(source.contains("class SignInPosted implements Runnable"));
        Assertions.assertFalse(source.contains("accessToken()"));
        String[] domains = {"accounts.google.com", "login.microsoftonline.com",
            "github.com/login", "oauth.apple.com", "example.com/oauth"};
        for (int index = 0; index < domains.length; index++) {
            Assertions.assertFalse(source.contains(domains[index]), domains[index]);
        }
    }

    @Test
    public void oauthAccountsStoreConfigAndReferencesWithoutTokens() throws Exception {
        Path root = Files.createTempDirectory("tetherolide-oauth-ui-");
        Database database = new Database(root);
        try {
            database.migrate();
            MemoryCredentialStore store = new MemoryCredentialStore();
            ProviderService service = new ProviderService(new AccountRepository(database), store);
            OAuthConfig config = new OAuthConfig("https://example.test/authorize",
                "https://example.test/token", "client-id", "http://localhost/callback",
                "openid profile", true);
            config.setDeviceAuthorizationUrl("https://example.test/device");
            ProviderAccount codeAccount = service.addOAuthAccount("custom-oauth-ui",
                "Code fixture", "", "oauth-authorization-code-pkce", config);
            Assertions.assertEquals("oauth-authorization-code-pkce", codeAccount.getAuthType());
            Assertions.assertTrue(codeAccount.getMetadataJson().contains("\"oauth\""));
            Assertions.assertTrue(codeAccount.getMetadataJson().contains("example.test/authorize"));
            Assertions.assertTrue(codeAccount.getMetadataJson().contains("\"accessRef\""));
            Assertions.assertTrue(codeAccount.getMetadataJson().contains("\"refreshRef\""));
            Assertions.assertTrue(store.list().isEmpty());
            OAuthConfig restored = service.oauthConfig(codeAccount.getId());
            Assertions.assertEquals(config.getAuthorizeUrl(), restored.getAuthorizeUrl());
            Assertions.assertEquals(config.getTokenUrl(), restored.getTokenUrl());
            Assertions.assertEquals(config.getClientId(), restored.getClientId());
            Assertions.assertEquals(config.getRedirectUri(), restored.getRedirectUri());
            Assertions.assertEquals(config.getScopes(), restored.getScopes());
            Assertions.assertEquals(config.getDeviceAuthorizationUrl(),
                restored.getDeviceAuthorizationUrl());
            Assertions.assertTrue(restored.isUsePkce());
            OAuthSession session = service.oauthSession(codeAccount.getId());
            Assertions.assertEquals(codeAccount.getCredentialRef(), session.getAccessRef());
            Assertions.assertTrue(session.getRefreshRef().length() > 0);
            ProviderAccount deviceAccount = service.addOAuthAccount("custom-oauth-ui",
                "Device fixture", "", "device-code", config);
            Assertions.assertEquals("device-code", deviceAccount.getAuthType());
            try {
                service.addOAuthAccount("custom-oauth-ui", "Bad fixture", "", "api-key", config);
                Assertions.fail("The API-key mode must not use the OAuth storage path");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("Unsupported"));
            }
        } finally {
            database.close();
        }
    }

    private static class MemoryCredentialStore implements CredentialStore {

        private final Map<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) throws IOException {
            secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            String secret = secrets.get(reference);
            if (secret == null) {
                throw new IOException("Unknown credential reference");
            }
            return secret;
        }

        public void delete(String reference) throws IOException {
            secrets.remove(reference);
        }

        public List<String> list() throws IOException {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
