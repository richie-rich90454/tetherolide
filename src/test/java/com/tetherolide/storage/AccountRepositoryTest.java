package com.tetherolide.storage;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies provider account and model round trips. */
public final class AccountRepositoryTest {

    private Path directory;
    private Database database;
    private AccountRepository accounts;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-account-");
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
    public void accountRoundTripWorks() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("openai");
        account.setDisplayName("Work account");
        account.setEndpoint("https://example.invalid/v1");
        account.setCredentialRef("keyring:work");
        this.accounts.save(account);

        ProviderAccount loaded = this.accounts.find(account.getId());
        Assertions.assertNotNull(loaded);
        Assertions.assertEquals("openai", loaded.getProviderId());
        Assertions.assertEquals("Work account", loaded.getDisplayName());
        Assertions.assertEquals("https://example.invalid/v1", loaded.getEndpoint());
        Assertions.assertEquals("keyring:work", loaded.getCredentialRef());

        List<ProviderAccount> all = this.accounts.list();
        Assertions.assertEquals(1, all.size());

        this.accounts.delete(account.getId());
        Assertions.assertNull(this.accounts.find(account.getId()));
        Assertions.assertEquals(0, this.accounts.list().size());
    }

    @Test
    public void discoveredModelsRetainCapabilities() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("ollama");
        this.accounts.save(account);

        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setStreaming(true);
        capabilities.setTools(true);
        capabilities.setVision(false);
        ModelDescriptor model = new ModelDescriptor();
        model.setId("llama3:8b");
        model.setProviderId("ollama");
        model.setAccountId(Ids.text(account.getId()));
        model.setDisplayName("Llama 3");
        model.setContextWindow(8192L);
        model.setCapabilities(capabilities);
        this.accounts.saveModel(model);

        List<ModelDescriptor> models = this.accounts.models(account.getId());
        Assertions.assertEquals(1, models.size());
        Assertions.assertEquals("llama3:8b", models.get(0).getId());
        Assertions.assertEquals(8192L, models.get(0).getContextWindow());
        Assertions.assertTrue(models.get(0).getCapabilities().isStreaming());
        Assertions.assertTrue(models.get(0).getCapabilities().isTools());
        Assertions.assertTrue(models.get(0).getCapabilities().isToolsKnown());
        Assertions.assertFalse(models.get(0).getCapabilities().isVision());
        Assertions.assertTrue(models.get(0).getCapabilities().isVisionKnown());
    }

    @Test
    public void unknownModelCapabilitiesRemainUnknownAfterPersistence() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("custom");
        this.accounts.save(account);

        ModelDescriptor model = new ModelDescriptor();
        model.setId("unclassified-model");
        model.setProviderId("custom");
        model.setAccountId(Ids.text(account.getId()));
        ModelCapabilities capabilities = new ModelCapabilities();
        model.setCapabilities(capabilities);
        this.accounts.saveModel(model);

        ModelCapabilities loaded = this.accounts.models(account.getId()).get(0).getCapabilities();
        Assertions.assertFalse(loaded.isTools());
        Assertions.assertFalse(loaded.isToolsKnown());
        Assertions.assertFalse(loaded.isVisionKnown());
    }
}
