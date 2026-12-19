package com.tetherolide.app;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies catalog import and community overlays against a real account store. */
public final class ProviderCatalogImportTest {

    @TempDir
    Path temporary;

    @Test
    public void importAddsThenUpdates() throws Exception {
        Context context = open();
        try {
            Path file = write("catalog.json", "[{\"id\":\"alpha\",\"display_name\":\"Alpha\","
                + "\"context_window\":1000},{\"id\":\"beta\"}]");
            ProviderService.ImportResult first =
                context.service.importCatalog(context.account, file);
            Assertions.assertEquals(2, first.getAdded());
            Assertions.assertEquals(0, first.getUpdated());
            Assertions.assertEquals(0, first.getSkipped());
            Assertions.assertEquals(0, first.getErrors().size());
            Assertions.assertEquals(2, context.accounts.models(context.account.getId()).size());

            ProviderService.ImportResult second =
                context.service.importCatalog(context.account, file);
            Assertions.assertEquals(0, second.getAdded());
            Assertions.assertEquals(2, second.getUpdated());
        } finally {
            context.close();
        }
    }

    @Test
    public void duplicateIdsAreDeduplicated() throws Exception {
        Context context = open();
        try {
            Path file = write("duplicates.json",
                "[{\"id\":\"same\",\"display_name\":\"First\"},{\"id\":\"same\"}]");
            ProviderService.ImportResult result =
                context.service.importCatalog(context.account, file);
            Assertions.assertEquals(1, result.getAdded());
            Assertions.assertEquals(1, result.getSkipped());
            List<ModelDescriptor> models =
                context.accounts.models(context.account.getId());
            Assertions.assertEquals(1, models.size());
            Assertions.assertEquals("First", models.get(0).getDisplayName());
        } finally {
            context.close();
        }
    }

    @Test
    public void malformedFilesAreRejected() throws Exception {
        Context context = open();
        try {
            final Path broken = write("broken.json", "{not json");
            final ProviderService service = context.service;
            final ProviderAccount account = context.account;
            Assertions.assertThrows(IOException.class, new ImportCall(service, account, broken));
            final Path empty = write("empty.json", "");
            Assertions.assertThrows(IOException.class, new ImportCall(service, account, empty));
        } finally {
            context.close();
        }
    }

    @Test
    public void oversizedFileIsRejected() throws Exception {
        Context context = open();
        try {
            byte[] oversized = new byte[(int) ProviderService.MAX_CATALOG_FILE_BYTES + 1];
            for (int index = 0; index < oversized.length; index++) {
                oversized[index] = (byte) ' ';
            }
            Path file = temporary.resolve("oversized.json");
            Files.write(file, oversized);
            Assertions.assertThrows(IOException.class,
                new ImportCall(context.service, context.account, file));
        } finally {
            context.close();
        }
    }

    @Test
    public void tooManyEntriesAreRejected() throws Exception {
        Context context = open();
        try {
            StringBuilder json = new StringBuilder("[");
            for (int index = 0; index <= ProviderService.MAX_CATALOG_ENTRIES; index++) {
                if (index > 0) {
                    json.append(',');
                }
                json.append("{\"id\":\"model-").append(index).append("\"}");
            }
            json.append(']');
            Path file = write("too-many.json", json.toString());
            Assertions.assertThrows(IOException.class,
                new ImportCall(context.service, context.account, file));
        } finally {
            context.close();
        }
    }

    @Test
    public void communityOverlayKeepsProviderValuesAndCountsUnknownIds() throws Exception {
        Context context = open();
        try {
            Path catalog = write("catalog.json", "[{\"id\":\"alpha\",\"display_name\":\"Alpha\","
                + "\"context_window\":1000,\"pricing\":{\"input_per_million\":\"2\"},"
                + "\"capabilities\":{\"tools\":true}}]");
            context.service.importCatalog(context.account, catalog);

            Path overlay = write("community.json", "{\"alpha\":{\"display_name\":\"Community\","
                + "\"context_window\":9999,\"pricing\":{\"input\":\"0.1\"},"
                + "\"capabilities\":{\"tools\":false,\"reasoning\":true}},"
                + "\"unknown-model\":{\"display_name\":\"Ghost\"}}");
            ProviderService.OverlayResult result =
                context.service.applyCommunityMetadata(overlay);
            Assertions.assertEquals(1, result.getApplied());
            Assertions.assertEquals(1, result.getUpdated());
            Assertions.assertEquals(1, result.getIgnored());
            Assertions.assertEquals(0, result.getErrors().size());

            ModelDescriptor model = find(context, "alpha");
            Assertions.assertEquals("Alpha", model.getDisplayName());
            Assertions.assertEquals(1000L, model.getContextWindow());
            Assertions.assertEquals("2", model.getInputPricePerMillion());
            Assertions.assertTrue(model.getCapabilities().isTools());
            Assertions.assertTrue(model.getCapabilities().isReasoning());
        } finally {
            context.close();
        }
    }

    @Test
    public void overlayIgnoresInvalidIdsAndLeavesModelsUntouched() throws Exception {
        Context context = open();
        try {
            Path catalog = write("catalog.json", "[{\"id\":\"alpha\"}]");
            context.service.importCatalog(context.account, catalog);
            StringBuilder longId = new StringBuilder();
            for (int index = 0; index < 513; index++) {
                longId.append('x');
            }
            Path overlay = write("community.json",
                "{\"" + longId + "\":{\"display_name\":\"Too Long\"}}");
            ProviderService.OverlayResult result =
                context.service.applyCommunityMetadata(overlay);
            Assertions.assertEquals(0, result.getApplied());
            Assertions.assertEquals(1, result.getIgnored());
            Assertions.assertEquals(0, result.getUpdated());
            Assertions.assertEquals("alpha", find(context, "alpha").getDisplayName());
        } finally {
            context.close();
        }
    }

    private ModelDescriptor find(Context context, String id) {
        List<ModelDescriptor> models = context.accounts.models(context.account.getId());
        for (int index = 0; index < models.size(); index++) {
            if (id.equals(models.get(index).getId())) {
                return models.get(index);
            }
        }
        throw new AssertionError("Missing model: " + id);
    }

    private Path write(String name, String content) throws IOException {
        Path file = temporary.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private Context open() throws Exception {
        Database database = new Database(Files.createTempDirectory("tetherolide-import-"));
        database.migrate();
        AccountRepository accounts = new AccountRepository(database);
        ProviderService service = new ProviderService(accounts, new MemoryCredentials());
        ProviderAccount account = service.addAccount("example", "Example", "", "key");
        return new Context(database, accounts, service, account);
    }

    private static final class Context {

        private final Database database;
        private final AccountRepository accounts;
        private final ProviderService service;
        private final ProviderAccount account;

        Context(Database database, AccountRepository accounts, ProviderService service,
                ProviderAccount account) {
            this.database = database;
            this.accounts = accounts;
            this.service = service;
            this.account = account;
        }

        void close() {
            database.close();
        }
    }

    private static final class ImportCall implements org.junit.jupiter.api.function.Executable {

        private final ProviderService service;
        private final ProviderAccount account;
        private final Path file;

        ImportCall(ProviderService service, ProviderAccount account, Path file) {
            this.service = service;
            this.account = account;
            this.file = file;
        }

        public void execute() throws Throwable {
            service.importCatalog(account, file);
        }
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
