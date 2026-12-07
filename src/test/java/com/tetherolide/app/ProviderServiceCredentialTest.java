package com.tetherolide.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.tetherolide.domain.ProviderAccount;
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
import org.junit.jupiter.api.Test;

/** OAuth refresh before use and credential cleanup when account persistence fails. */
class ProviderServiceCredentialTest {

    @Test
    void expiredOAuthTokenIsRefreshedBeforeAdapterHandoff() throws Exception {
        AppHttpFixture fixture = new AppHttpFixture();
        Database database = new Database(Files.createTempDirectory("tetherolide-oauth-refresh-"));
        try {
            database.migrate();
            AccountRepository accounts = new AccountRepository(database);
            MemoryCredentialStore store = new MemoryCredentialStore();
            ProviderService service = new ProviderService(accounts, store);
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(fixture.baseUrl() + "/token");
            config.setClientId("client");
            ProviderAccount account = service.addOAuthAccount("oauth-fixture", "OAuth fixture",
                "http://127.0.0.1:9/v1", "oauth-authorization-code-pkce", config);
            OAuthSession session = service.oauthSession(account.getId());
            session.save(new TokenResponse("old-access", "refresh-secret", "Bearer", 1L));
            assertTrue(session.isExpired());
            fixture.setBody("{\"access_token\":\"new-access\",\"token_type\":\"Bearer\","
                + "\"expires_in\":3600}");

            service.adapter(account);

            assertEquals("new-access", store.read(account.getCredentialRef()));
            assertEquals("refresh-secret", store.read(session.getRefreshRef()));
            assertTrue(fixture.lastRequestBody().contains("grant_type=refresh_token"));
            String note = service.getLastRoutingNote();
            if (note != null) {
                assertTrue(!note.contains("new-access"));
                assertTrue(!note.contains("refresh-secret"));
            }
        } finally {
            database.close();
            fixture.close();
        }
    }

    @Test
    void failedAccountSaveDoesNotOrphanTheCredential() throws Exception {
        Database database = new Database(Files.createTempDirectory("tetherolide-credential-"));
        database.migrate();
        AccountRepository accounts = new AccountRepository(database);
        MemoryCredentialStore store = new MemoryCredentialStore();
        ProviderService service = new ProviderService(accounts, store);
        database.close();
        try {
            service.addAccount("orphan-fixture", "Orphan", "http://127.0.0.1:9/v1", "secret");
            fail("save should have failed on a closed database");
        } catch (RuntimeException expected) {
            assertTrue(store.list().isEmpty());
        }
    }

    private static final class MemoryCredentialStore implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) throws IOException {
            secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            return secrets.get(reference);
        }

        public void delete(String reference) throws IOException {
            secrets.remove(reference);
        }

        public List<String> list() throws IOException {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
