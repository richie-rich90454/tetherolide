package com.tetherolide.app;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.AnthropicAdapter;
import com.tetherolide.provider.OllamaAdapter;
import com.tetherolide.provider.OpenAiCompatibleAdapter;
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

/** Router selection and fallback policy with local descriptors and an isolated database. */
public class ProviderRoutingTest {

    @Test
    public void routerSelectsAdapterByProtocol() {
        CredentialStore credentials = new RoutingCredentials();
        Assertions.assertTrue(ProviderRouter.create(descriptor("openai-compatible"), credentials)
            instanceof OpenAiCompatibleAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("anthropic"), credentials)
            instanceof AnthropicAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("ollama"), credentials)
            instanceof OllamaAdapter);
        Assertions.assertTrue(ProviderRouter.create(descriptor("unrecognized"), credentials)
            instanceof OpenAiCompatibleAdapter);
    }

    @Test
    public void discoveredModelIsReturnedVerbatim() throws Exception {
        RoutingFixture fixture = new RoutingFixture();
        try {
            addModel(fixture.accounts, fixture.account, "discovered-model");
            Assertions.assertEquals("discovered-model",
                fixture.service.resolveModel(fixture.account, "discovered-model"));
            Assertions.assertEquals("", fixture.service.getLastRoutingNote());
        } finally {
            fixture.close();
        }
    }

    @Test
    public void absentModelIsPassedThroughWhenFallbackIsDisabled() throws Exception {
        RoutingFixture fixture = new RoutingFixture();
        try {
            addModel(fixture.accounts, fixture.account, "discovered-model");
            Assertions.assertFalse(fixture.service.isFallbackEnabled());
            Assertions.assertEquals("not-discovered",
                fixture.service.resolveModel(fixture.account, "not-discovered"));
            Assertions.assertTrue(fixture.service.getLastRoutingNote().contains("verbatim"));
            Assertions.assertFalse(fixture.service.getLastRoutingNote().contains("discovered-model"));
        } finally {
            fixture.close();
        }
    }

    @Test
    public void fallbackAppliesOnlyWhenExplicitlyEnabledAndIsDisclosed() throws Exception {
        RoutingFixture fixture = new RoutingFixture();
        try {
            addModel(fixture.accounts, fixture.account, "first-discovered");
            addModel(fixture.accounts, fixture.account, "second-discovered");
            Assertions.assertEquals("missing-model",
                fixture.service.resolveModel(fixture.account, "missing-model"));

            fixture.service.setFallbackEnabled(true);
            Assertions.assertTrue(fixture.service.isFallbackEnabled());
            Assertions.assertEquals("first-discovered",
                fixture.service.resolveModel(fixture.account, "missing-model"));
            String note = fixture.service.getLastRoutingNote();
            Assertions.assertTrue(note.contains("fallback"), note);
            Assertions.assertTrue(note.contains("unavailable"), note);
            Assertions.assertTrue(note.contains("first-discovered"), note);

            fixture.service.setFallbackEnabled(false);
            Assertions.assertFalse(fixture.service.isFallbackEnabled());
            Assertions.assertEquals("missing-model",
                fixture.service.resolveModel(fixture.account, "missing-model"));
            Assertions.assertTrue(fixture.service.getLastRoutingNote().contains("verbatim"));
        } finally {
            fixture.close();
        }
    }

    @Test
    public void arbitraryModelIdentifierIsPassedThrough() throws Exception {
        String arbitrary = "org.example/custom-model:v3-preview+build.7@sha256";
        RoutingFixture fixture = new RoutingFixture();
        try {
            addModel(fixture.accounts, fixture.account, arbitrary);
            Assertions.assertEquals(arbitrary,
                fixture.service.resolveModel(fixture.account, arbitrary));
            Assertions.assertEquals("another/arbitrary:id:tag",
                fixture.service.resolveModel(fixture.account, "another/arbitrary:id:tag"));
            Assertions.assertTrue(fixture.service.getLastRoutingNote().contains("verbatim"));
        } finally {
            fixture.close();
        }
    }

    private static ProviderDescriptor descriptor(String protocol) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("fixture-" + protocol);
        descriptor.setDisplayName("Fixture " + protocol);
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl("http://127.0.0.1:9");
        return descriptor;
    }

    private static void addModel(AccountRepository accounts, ProviderAccount account, String id) {
        ModelDescriptor model = new ModelDescriptor();
        model.setId(id);
        model.setDisplayName(id);
        model.setProviderId(account.getProviderId());
        model.setAccountId(Ids.text(account.getId()));
        accounts.saveModel(model);
    }

    private static final class RoutingFixture implements AutoCloseable {

        private final Database database;
        final AccountRepository accounts;
        final ProviderService service;
        final ProviderAccount account;

        RoutingFixture() throws Exception {
            database = new Database(Files.createTempDirectory("tetherolide-routing-"));
            database.migrate();
            accounts = new AccountRepository(database);
            service = new ProviderService(accounts, new RoutingCredentials());
            account = service.addAccount("routing-fixture", "Local fixture",
                "http://127.0.0.1:9/v1", "fixture-key");
        }

        public void close() {
            database.close();
        }
    }

    private static final class RoutingCredentials implements CredentialStore {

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
