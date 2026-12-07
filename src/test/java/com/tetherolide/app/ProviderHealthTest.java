package com.tetherolide.app;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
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

/** Health observations are recorded per account with a timestamp. */
class ProviderHealthTest {

    @Test
    void checkHealthRecordsHealthyAndUnhealthyStates() throws Exception {
        AppHttpFixture fixture = new AppHttpFixture();
        Database database = new Database(Files.createTempDirectory("tetherolide-health-"));
        try {
            database.migrate();
            AccountRepository accounts = new AccountRepository(database);
            ProviderService service = new ProviderService(accounts, new HealthCredentials());
            ProviderAccount account = service.addAccount("health-fixture", "Health fixture",
                fixture.baseUrl(), "key");
            fixture.setBody("{\"data\":[{\"id\":\"model-1\"}]}");

            ProviderHealth healthy = service.checkHealth(account.getId());
            Assertions.assertTrue(healthy.isHealthy());
            Assertions.assertTrue(healthy.getCheckedAt() > 0);
            Assertions.assertEquals(ProviderHealth.HEALTHY,
                service.lastHealth(account.getId()).getState());

            fixture.close();
            ProviderHealth unhealthy = service.checkHealth(account.getId());
            Assertions.assertFalse(unhealthy.isHealthy());
            Assertions.assertEquals(ProviderHealth.UNHEALTHY,
                service.lastHealth(account.getId()).getState());
        } finally {
            database.close();
            fixture.close();
        }
    }

    @Test
    void uncheckedAccountReportsUnknownWithNoTimestamp() {
        DashboardFixture fixture = new DashboardFixture();
        try {
            ProviderHealth health = fixture.service.lastHealth(fixture.account.getId());
            Assertions.assertEquals(ProviderHealth.UNKNOWN, health.getState());
            Assertions.assertEquals(0, health.getCheckedAt());
        } catch (Exception error) {
            throw new AssertionError(error);
        } finally {
            fixture.close();
        }
    }

    private static final class DashboardFixture implements AutoCloseable {

        private final Database database;
        private final ProviderService service;
        private final ProviderAccount account;

        DashboardFixture() {
            try {
                database = new Database(Files.createTempDirectory("tetherolide-health-unknown-"));
                database.migrate();
                AccountRepository accounts = new AccountRepository(database);
                service = new ProviderService(accounts, new HealthCredentials());
                account = service.addAccount("health-fixture", "Health fixture",
                    "http://127.0.0.1:9/v1", "key");
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }

        public void close() {
            database.close();
        }
    }

    private static final class HealthCredentials implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) {
            secrets.put(reference, secret);
        }

        public String read(String reference) {
            return secrets.get(reference);
        }

        public void delete(String reference) {
            secrets.remove(reference);
        }

        public List<String> list() throws IOException {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
