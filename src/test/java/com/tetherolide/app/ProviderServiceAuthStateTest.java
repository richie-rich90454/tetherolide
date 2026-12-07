package com.tetherolide.app;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.auth.AuthState;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.provider.auth.TokenResponse;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Per-account refresh lifecycle tracked beside the OAuth session. */
public final class ProviderServiceAuthStateTest {

    @Test
    public void successfulRefreshRecordsExpiryAndRefreshTime() throws Exception {
        AppHttpFixture fixture = new AppHttpFixture();
        Database database = new Database(Files.createTempDirectory("tetherolide-auth-state-"));
        try {
            database.migrate();
            fixture.setBody("{\"access_token\":\"new-access-secret\","
                    + "\"token_type\":\"Bearer\",\"expires_in\":3600}");
            ProviderService service = new ProviderService(new AccountRepository(database),
                    new StoredCredentials());
            ProviderAccount account = oauthAccount(service, fixture.baseUrl() + "/token");
            OAuthSession session = service.oauthSession(account.getId());
            session.save(new TokenResponse("old-access-secret", "refresh-secret",
                    "Bearer", 1L));

            service.adapter(account);

            AuthState state = service.authState(account.getId());
            Assertions.assertTrue(state.getExpiresAt() > System.currentTimeMillis());
            Assertions.assertTrue(state.getLastRefreshAt() > 0L);
            Assertions.assertEquals(AuthState.ERROR_NONE, state.getLastErrorKind());
            Assertions.assertFalse(state.toString().contains("access-secret"));
            Assertions.assertFalse(state.toString().contains("refresh-secret"));
        } finally {
            database.close();
            fixture.close();
        }
    }

    @Test
    public void rejectedRefreshRecordsOnlyTheNormalizedErrorKind() throws Exception {
        AppHttpFixture fixture = new AppHttpFixture();
        Database database = new Database(Files.createTempDirectory("tetherolide-auth-state-"));
        try {
            database.migrate();
            fixture.setBody("{}");
            ProviderService service = new ProviderService(new AccountRepository(database),
                    new StoredCredentials());
            ProviderAccount account = oauthAccount(service, fixture.baseUrl() + "/token");
            OAuthSession session = service.oauthSession(account.getId());
            session.save(new TokenResponse("old-access-secret", "refresh-secret",
                    "Bearer", 1L));

            service.adapter(account);

            AuthState state = service.authState(account.getId());
            Assertions.assertEquals(AuthState.ERROR_REJECTED, state.getLastErrorKind());
            Assertions.assertTrue(state.getLastErrorAt() > 0L);
            Assertions.assertEquals(0L, state.getLastRefreshAt());
            Assertions.assertFalse(state.toString().contains("old-access-secret"));
        } finally {
            database.close();
            fixture.close();
        }
    }

    @Test
    public void unreachableTokenEndpointRecordsANetworkError() throws Exception {
        Database database = new Database(Files.createTempDirectory("tetherolide-auth-state-"));
        try {
            database.migrate();
            ProviderService service = new ProviderService(new AccountRepository(database),
                    new StoredCredentials());
            ProviderAccount account = oauthAccount(service, "http://127.0.0.1:9/token");
            OAuthSession session = service.oauthSession(account.getId());
            session.save(new TokenResponse("old-access-secret", "refresh-secret",
                    "Bearer", 1L));

            service.adapter(account);

            AuthState state = service.authState(account.getId());
            Assertions.assertEquals(AuthState.ERROR_NETWORK, state.getLastErrorKind());
        } finally {
            database.close();
        }
    }

    private static ProviderAccount oauthAccount(ProviderService service, String tokenUrl)
            throws Exception {
        OAuthConfig config = new OAuthConfig();
        config.setTokenUrl(tokenUrl);
        config.setClientId("client");
        return service.addOAuthAccount("oauth-fixture", "OAuth fixture",
                "http://127.0.0.1:9/v1", "oauth-authorization-code-pkce", config);
    }

    private static final class StoredCredentials implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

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
