package com.tetherolide.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Discovery keeps history but marks models the provider no longer advertises. */
class ProviderCatalogReconcileTest {

    @Test
    void unadvertisedModelsAreMarkedUnavailableAndReappearAsAvailable() throws Exception {
        AppHttpFixture fixture = new AppHttpFixture();
        Database database = new Database(Files.createTempDirectory("tetherolide-reconcile-"));
        try {
            database.migrate();
            AccountRepository accounts = new AccountRepository(database);
            ProviderService service = new ProviderService(accounts, new MemoryCredentials());
            ProviderAccount account = service.addAccount("reconcile-fixture", "Fixture",
                fixture.baseUrl(), "key");
            saveModel(accounts, account, "stale-model");
            saveModel(accounts, account, "kept-model");
            fixture.setBody("{\"data\":[{\"id\":\"kept-model\"},{\"id\":\"fresh-model\"}]}");

            assertEquals(2, service.discover(account.getId()));

            assertEquals("unavailable", find(accounts, account, "stale-model")
                .getAvailabilityStatus());
            assertEquals("", find(accounts, account, "kept-model").getAvailabilityStatus());
            assertNotNull(find(accounts, account, "fresh-model"));

            fixture.setBody("{\"data\":[{\"id\":\"stale-model\"},{\"id\":\"kept-model\"},"
                + "{\"id\":\"fresh-model\"}]}");
            assertEquals(3, service.discover(account.getId()));
            assertEquals("available", find(accounts, account, "stale-model")
                .getAvailabilityStatus());
        } finally {
            database.close();
            fixture.close();
        }
    }

    private static void saveModel(AccountRepository accounts, ProviderAccount account, String id) {
        ModelDescriptor model = new ModelDescriptor();
        model.setId(id);
        model.setDisplayName(id);
        model.setProviderId(account.getProviderId());
        model.setAccountId(Ids.text(account.getId()));
        accounts.saveModel(model);
    }

    private static ModelDescriptor find(AccountRepository accounts, ProviderAccount account,
            String id) {
        List<ModelDescriptor> models = accounts.models(account.getId());
        for (int index = 0; index < models.size(); index++) {
            if (id.equals(models.get(index).getId())) {
                return models.get(index);
            }
        }
        throw new AssertionError("Missing model: " + id);
    }

    private static final class MemoryCredentials implements CredentialStore {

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
