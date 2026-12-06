package com.tetherolide.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.SettingRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CredentialStoreFactoryTest {

    @Test
    void migratesAndVerifiesLegacyCredentialsBeforeRemovingTheEncryptedCopy(
            @TempDir Path directory) throws Exception {
        Database database = new Database(directory.resolve("database"));
        database.migrate();
        try {
            SettingRepository settings = new SettingRepository(database);
            settings.put("credential.password", "legacy-unlock-key");
            Path credentialDirectory = directory.resolve("credentials");
            EncryptedCredentialStore fallback = new EncryptedCredentialStore(
                    credentialDirectory, "legacy-unlock-key".toCharArray());
            fallback.store("provider:first", "first-secret");
            fallback.store("provider:second", "second-secret");
            MemoryNativeStore nativeStore = new MemoryNativeStore();

            CredentialStore migrated = CredentialStoreFactory.migrate(credentialDirectory,
                    settings, nativeStore, fallback);

            assertEquals("first-secret", migrated.read("provider:first"));
            assertEquals("second-secret", migrated.read("provider:second"));
            assertEquals(Arrays.asList("provider:first", "provider:second"), nativeStore.list());
            assertFalse(Files.exists(credentialDirectory));
            assertEquals("", settings.get("credential.password", ""));
        } finally {
            database.close();
        }
    }

    @Test
    void preservesEncryptedCredentialsWhenNativeMigrationFails(@TempDir Path directory)
            throws Exception {
        Database database = new Database(directory.resolve("database"));
        database.migrate();
        try {
            SettingRepository settings = new SettingRepository(database);
            settings.put("credential.password", "legacy-unlock-key");
            Path credentialDirectory = directory.resolve("credentials");
            EncryptedCredentialStore fallback = new EncryptedCredentialStore(
                    credentialDirectory, "legacy-unlock-key".toCharArray());
            fallback.store("provider:retained", "still-available");
            MemoryNativeStore nativeStore = new MemoryNativeStore();
            nativeStore.failWrites = true;

            CredentialStore composite = CredentialStoreFactory.migrate(credentialDirectory,
                    settings, nativeStore, fallback);

            assertEquals("still-available", composite.read("provider:retained"));
            assertTrue(Files.isDirectory(credentialDirectory));
            assertEquals("legacy-unlock-key", settings.get("credential.password", ""));
        } finally {
            database.close();
        }
    }

    private static final class MemoryNativeStore implements NativeCredentialStore {
        private final Map<String, String> secrets = new HashMap<String, String>();
        private boolean failWrites;

        public String platformName() {
            return "test native store";
        }

        public void store(String reference, String secret) throws IOException {
            if (failWrites) {
                throw new IOException("Injected native-store failure");
            }
            secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            String secret = secrets.get(reference);
            if (secret == null) {
                throw new CredentialNotFoundException();
            }
            return secret;
        }

        public void delete(String reference) {
            secrets.remove(reference);
        }

        public List<String> list() {
            ArrayList<String> references = new ArrayList<String>(secrets.keySet());
            java.util.Collections.sort(references);
            return references;
        }
    }
}
