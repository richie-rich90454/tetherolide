package com.tetherolide.storage;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the V6 model metadata columns round trip through the repository. */
public final class ModelMetadataPersistenceTest {

    @TempDir
    Path directory;

    @Test
    public void richMetadataRoundTripsThroughRepository() {
        Database database = new Database(this.directory);
        try {
            database.migrate();
            AccountRepository accounts = new AccountRepository(database);
            ProviderAccount account = new ProviderAccount();
            account.setProviderId("example");
            accounts.save(account);

            ModelCapabilities capabilities = new ModelCapabilities();
            capabilities.setAudio(true);
            capabilities.setVideo(false);
            capabilities.setDocument(true);

            ModelDescriptor model = new ModelDescriptor();
            model.setId("example-large");
            model.setDisplayName("Example Large");
            model.setProviderId("example");
            model.setAccountId(Ids.text(account.getId()));
            model.setContextWindow(200000L);
            model.setCapabilities(capabilities);
            model.setInputModalities("text,image,audio");
            model.setOutputModalities("text");
            model.setTokenizerId("example-tokenizer");
            model.setCacheBehavior("automatic prefix cache");
            model.setInputPricePerMillion("3.5");
            model.setOutputPricePerMillion("7");
            model.setPricingCurrency("USD");
            model.setAvailabilityStatus("available");
            model.setMetadataSchemaVersion(2);
            accounts.saveModel(model);

            List<ModelDescriptor> loaded = accounts.models(account.getId());
            Assertions.assertEquals(1, loaded.size());
            ModelDescriptor stored = loaded.get(0);
            Assertions.assertEquals("text,image,audio", stored.getInputModalities());
            Assertions.assertEquals("text", stored.getOutputModalities());
            Assertions.assertEquals("example-tokenizer", stored.getTokenizerId());
            Assertions.assertEquals("automatic prefix cache", stored.getCacheBehavior());
            Assertions.assertEquals("3.5", stored.getInputPricePerMillion());
            Assertions.assertEquals("7", stored.getOutputPricePerMillion());
            Assertions.assertEquals("USD", stored.getPricingCurrency());
            Assertions.assertEquals("available", stored.getAvailabilityStatus());
            Assertions.assertEquals(2, stored.getMetadataSchemaVersion());
            Assertions.assertTrue(stored.getCapabilities().isAudio());
            Assertions.assertTrue(stored.getCapabilities().isAudioKnown());
            Assertions.assertFalse(stored.getCapabilities().isVideo());
            Assertions.assertTrue(stored.getCapabilities().isVideoKnown());
            Assertions.assertTrue(stored.getCapabilities().isDocument());
            Assertions.assertTrue(stored.getCapabilities().isDocumentKnown());
        } finally {
            database.close();
        }
    }

    @Test
    public void unknownMetadataStaysUnknownAfterPersistence() {
        Database database = new Database(this.directory);
        try {
            database.migrate();
            AccountRepository accounts = new AccountRepository(database);
            ProviderAccount account = new ProviderAccount();
            account.setProviderId("custom");
            accounts.save(account);

            ModelDescriptor model = new ModelDescriptor();
            model.setId("unclassified");
            model.setProviderId("custom");
            model.setAccountId(Ids.text(account.getId()));
            accounts.saveModel(model);

            ModelDescriptor stored = accounts.models(account.getId()).get(0);
            Assertions.assertEquals("", stored.getInputModalities());
            Assertions.assertEquals("", stored.getOutputModalities());
            Assertions.assertEquals("", stored.getTokenizerId());
            Assertions.assertEquals("", stored.getCacheBehavior());
            Assertions.assertEquals("", stored.getInputPricePerMillion());
            Assertions.assertEquals("", stored.getOutputPricePerMillion());
            Assertions.assertEquals("", stored.getPricingCurrency());
            Assertions.assertEquals("", stored.getAvailabilityStatus());
            Assertions.assertEquals(0, stored.getMetadataSchemaVersion());
            Assertions.assertFalse(stored.getCapabilities().isAudioKnown());
            Assertions.assertFalse(stored.getCapabilities().isVideoKnown());
            Assertions.assertFalse(stored.getCapabilities().isDocumentKnown());
        } finally {
            database.close();
        }
    }
}
