package com.tetherolide.app;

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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Transparent candidate ranking for the explicitly enabled fallback policy. */
class ProviderRoutingRankingTest {

    @Test
    void ranksByToolsThenContextThenModalityAndSkipsUnavailable() throws Exception {
        RankingFixture fixture = new RankingFixture();
        try {
            ModelDescriptor cheap = fixture.model("no-tools");
            cheap.getCapabilities().setTools(false);
            cheap.setInputModalities("text");
            cheap.setContextWindow(100000);
            cheap.setInputPricePerMillion("0.1");
            fixture.save(cheap);

            ModelDescriptor capable = fixture.model("tool-model");
            capable.getCapabilities().setTools(true);
            capable.setInputModalities("text");
            capable.setContextWindow(8000);
            capable.setInputPricePerMillion("5.0");
            fixture.save(capable);

            ModelDescriptor tiny = fixture.model("tiny-context");
            tiny.getCapabilities().setTools(true);
            tiny.setInputModalities("text");
            tiny.setContextWindow(100);
            tiny.setInputPricePerMillion("0.01");
            fixture.save(tiny);

            ModelDescriptor unavailable = fixture.model("unavailable");
            unavailable.getCapabilities().setTools(true);
            unavailable.setInputModalities("text");
            unavailable.setContextWindow(100000);
            unavailable.setInputPricePerMillion("0.01");
            unavailable.setAvailabilityStatus("unavailable");
            fixture.save(unavailable);

            fixture.service.setFallbackEnabled(true);
            ProviderService.RoutingRequirements requirements =
                new ProviderService.RoutingRequirements();
            requirements.setRequireTools(true);
            requirements.setRequiredContextTokens(4000);
            requirements.setRequiredInputModality("text");

            Assertions.assertEquals("tool-model",
                fixture.service.resolveModel(fixture.account, "missing", requirements));
            String note = fixture.service.getLastRoutingNote();
            Assertions.assertTrue(note.contains("fallback"), note);
            Assertions.assertTrue(note.contains("unavailable"), note);
            Assertions.assertTrue(note.contains("tool-model"), note);
        } finally {
            fixture.close();
        }
    }

    @Test
    void preferenceBreaksATieBeforeCost() throws Exception {
        RankingFixture fixture = new RankingFixture();
        try {
            fixture.save(fixture.model("preferred-a"));
            fixture.save(fixture.model("preferred-b"));
            fixture.service.setFallbackEnabled(true);
            ProviderService.RoutingRequirements requirements =
                new ProviderService.RoutingRequirements();
            requirements.setPreferredModelId("preferred-b");
            Assertions.assertEquals("preferred-b",
                fixture.service.resolveModel(fixture.account, "missing", requirements));
        } finally {
            fixture.close();
        }
    }

    @Test
    void costBreaksTheFinalTieWhenPricingIsKnown() throws Exception {
        RankingFixture fixture = new RankingFixture();
        try {
            ModelDescriptor expensive = fixture.model("expensive");
            expensive.setInputPricePerMillion("9.0");
            fixture.save(expensive);
            ModelDescriptor cheap = fixture.model("cheap");
            cheap.setInputPricePerMillion("1.0");
            fixture.save(cheap);
            fixture.service.setFallbackEnabled(true);
            Assertions.assertEquals("cheap",
                fixture.service.resolveModel(fixture.account, "missing",
                    new ProviderService.RoutingRequirements()));
        } finally {
            fixture.close();
        }
    }

    @Test
    void fallbackStaysOffUntilEnabled() throws Exception {
        RankingFixture fixture = new RankingFixture();
        try {
            fixture.save(fixture.model("only-model"));
            Assertions.assertEquals("missing",
                fixture.service.resolveModel(fixture.account, "missing"));
            Assertions.assertTrue(fixture.service.getLastRoutingNote().contains("verbatim"));
        } finally {
            fixture.close();
        }
    }

    private static final class RankingFixture implements AutoCloseable {

        private final Database database;
        private final AccountRepository accounts;
        private final ProviderService service;
        private final ProviderAccount account;

        RankingFixture() throws Exception {
            database = new Database(Files.createTempDirectory("tetherolide-ranking-"));
            database.migrate();
            accounts = new AccountRepository(database);
            service = new ProviderService(accounts, new RankingCredentials());
            account = service.addAccount("ranking-fixture", "Ranking fixture",
                "http://127.0.0.1:9/v1", "key");
        }

        ModelDescriptor model(String id) {
            ModelDescriptor model = new ModelDescriptor();
            model.setId(id);
            model.setDisplayName(id);
            model.setProviderId(account.getProviderId());
            model.setAccountId(Ids.text(account.getId()));
            return model;
        }

        void save(ModelDescriptor model) {
            accounts.saveModel(model);
        }

        public void close() {
            database.close();
        }
    }

    private static final class RankingCredentials implements CredentialStore {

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
