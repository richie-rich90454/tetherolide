package com.tetherolide.storage;

import com.tetherolide.domain.ProviderAccount;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runtime state is stored in the existing metadata JSON, without a migration. */
public final class AccountStatePersistenceTest {

    private Path directory;
    private Database database;
    private AccountRepository accounts;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-account-state-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.accounts = new AccountRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void runtimeStateRoundTripsThroughMetadata() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("openai");
        account.setLastErrorKind("RATE_LIMIT");
        account.setLastErrorAt(1000L);
        account.setLastSuccessAt(2000L);
        account.setQuotaNote("10 requests per minute");
        account.setAuthErrorKind("rejected");
        account.setAuthErrorAt(3000L);
        account.setAuthRefreshAt(4000L);
        this.accounts.save(account);

        ProviderAccount loaded = this.accounts.find(account.getId());
        Assertions.assertEquals("RATE_LIMIT", loaded.getLastErrorKind());
        Assertions.assertEquals(1000L, loaded.getLastErrorAt());
        Assertions.assertEquals(2000L, loaded.getLastSuccessAt());
        Assertions.assertEquals("10 requests per minute", loaded.getQuotaNote());
        Assertions.assertEquals("rejected", loaded.getAuthErrorKind());
        Assertions.assertEquals(3000L, loaded.getAuthErrorAt());
        Assertions.assertEquals(4000L, loaded.getAuthRefreshAt());
    }

    @Test
    public void clearingStateKeepsUnrelatedMetadata() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("openai");
        account.setMetadataJson("{\"oauth\":\"config\",\"accessRef\":\"access-ref\"}");
        account.setLastErrorKind("AUTH");
        account.setLastErrorAt(1000L);
        account.setQuotaNote("temporary");
        this.accounts.save(account);

        ProviderAccount stored = this.accounts.find(account.getId());
        stored.clearRuntimeState();
        this.accounts.save(stored);

        ProviderAccount cleared = this.accounts.find(account.getId());
        Assertions.assertEquals("", cleared.getLastErrorKind());
        Assertions.assertEquals(0L, cleared.getLastErrorAt());
        Assertions.assertEquals("", cleared.getQuotaNote());
        Assertions.assertTrue(cleared.getMetadataJson().contains("accessRef"));
        Assertions.assertTrue(cleared.getMetadataJson().contains("oauth"));
    }

    @Test
    public void twoAccountsOfTheSameProviderKeepIndependentState() {
        ProviderAccount first = new ProviderAccount();
        first.setProviderId("openai");
        first.setLastErrorKind("AUTH");
        ProviderAccount second = new ProviderAccount();
        second.setProviderId("openai");
        second.setLastErrorKind("UNAVAILABLE");
        this.accounts.save(first);
        this.accounts.save(second);

        Assertions.assertEquals("AUTH", this.accounts.find(first.getId()).getLastErrorKind());
        Assertions.assertEquals("UNAVAILABLE", this.accounts.find(second.getId()).getLastErrorKind());
    }

    @Test
    public void stateNeverStoresTheCredentialReferenceValue() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("openai");
        account.setCredentialRef("credential-secret-reference");
        account.setLastErrorKind("AUTH");
        this.accounts.save(account);

        ProviderAccount loaded = this.accounts.find(account.getId());
        Assertions.assertEquals("credential-secret-reference", loaded.getCredentialRef());
        Assertions.assertFalse(loaded.getMetadataJson().contains("credential-secret-reference"));
    }
}
