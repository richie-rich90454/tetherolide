package com.tetherolide.app;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** ProviderService records and clears the per-account runtime state. */
public final class ProviderServiceAccountStateTest {

    private Database database;
    private AccountRepository repository;
    private ProviderService service;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(Files.createTempDirectory("tetherolide-service-state-"));
        this.database.migrate();
        this.repository = new AccountRepository(this.database);
        this.service = new ProviderService(this.repository, new StoredCredentials());
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    private ProviderAccount account(String providerId) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId(providerId);
        this.repository.save(account);
        return account;
    }

    @Test
    public void failureIsRecordedAndSuccessClearsIt() {
        ProviderAccount account = account("openai");

        this.service.recordRequestFailure(account.getId(), "RATE_LIMIT", "429 from provider");
        ProviderAccount failed = this.repository.find(account.getId());
        Assertions.assertEquals("RATE_LIMIT", failed.getLastErrorKind());
        Assertions.assertTrue(failed.getLastErrorAt() > 0L);
        Assertions.assertEquals("429 from provider", failed.getQuotaNote());

        this.service.recordRequestSuccess(account.getId());
        ProviderAccount recovered = this.repository.find(account.getId());
        Assertions.assertEquals("", recovered.getLastErrorKind());
        Assertions.assertEquals(0L, recovered.getLastErrorAt());
        Assertions.assertTrue(recovered.getLastSuccessAt() > 0L);
    }

    @Test
    public void failureWithoutAKindIsNormalized() {
        ProviderAccount account = account("openai");
        this.service.recordRequestFailure(account.getId(), "", null);
        Assertions.assertEquals("UNKNOWN",
            this.repository.find(account.getId()).getLastErrorKind());
    }

    @Test
    public void authLifecycleIsRecordedThenClearedByASuccessfulRefresh() {
        ProviderAccount account = account("openai");

        this.service.recordAuthLifecycle(account.getId(), false, "network");
        ProviderAccount failed = this.repository.find(account.getId());
        Assertions.assertEquals("network", failed.getAuthErrorKind());
        Assertions.assertTrue(failed.getAuthErrorAt() > 0L);

        this.service.recordAuthLifecycle(account.getId(), true, "");
        ProviderAccount refreshed = this.repository.find(account.getId());
        Assertions.assertEquals("", refreshed.getAuthErrorKind());
        Assertions.assertEquals(0L, refreshed.getAuthErrorAt());
        Assertions.assertTrue(refreshed.getAuthRefreshAt() > 0L);
    }

    @Test
    public void resetClearsEveryRecordedValue() {
        ProviderAccount account = account("openai");
        this.service.recordRequestFailure(account.getId(), "AUTH", "quota");
        this.service.recordAuthLifecycle(account.getId(), false, "rejected");

        this.service.resetAccountState(account.getId());

        ProviderAccount cleared = this.repository.find(account.getId());
        Assertions.assertEquals("", cleared.getLastErrorKind());
        Assertions.assertEquals(0L, cleared.getLastErrorAt());
        Assertions.assertEquals("", cleared.getQuotaNote());
        Assertions.assertEquals("", cleared.getAuthErrorKind());
    }

    @Test
    public void accountsOfTheSameProviderStayIndependent() {
        ProviderAccount first = account("openai");
        ProviderAccount second = account("openai");

        this.service.recordRequestFailure(first.getId(), "AUTH", null);
        this.service.recordRequestFailure(second.getId(), "UNAVAILABLE", null);

        Assertions.assertEquals("AUTH", this.repository.find(first.getId()).getLastErrorKind());
        Assertions.assertEquals("UNAVAILABLE",
            this.repository.find(second.getId()).getLastErrorKind());
    }

    @Test
    public void refreshReturnsThePersistedState() {
        ProviderAccount account = account("openai");
        this.service.recordRequestFailure(account.getId(), "CONTENT_FILTER", null);

        ProviderAccount refreshed = this.service.refreshAccountState(account.getId());
        Assertions.assertEquals("CONTENT_FILTER", refreshed.getLastErrorKind());
        Assertions.assertNull(this.service.refreshAccountState(null));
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
