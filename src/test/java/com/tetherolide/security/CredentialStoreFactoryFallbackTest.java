package com.tetherolide.security;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.SettingRepository;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The encrypted fallback must never write its unlock key next to the ciphertext. */
public final class CredentialStoreFactoryFallbackTest {

    private static final String STORE_PROPERTY = "tetherolide.credential-store";
    private static final String PASS_PROPERTY = "tetherolide.credential-passphrase";

    @TempDir
    Path directory;

    private Database database;
    private String previousStore;
    private String previousPassphrase;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        this.previousStore = System.getProperty(STORE_PROPERTY);
        this.previousPassphrase = System.getProperty(PASS_PROPERTY);
        System.setProperty(STORE_PROPERTY, "encrypted");
    }

    @AfterEach
    public void tearDown() {
        restore(STORE_PROPERTY, this.previousStore);
        restore(PASS_PROPERTY, this.previousPassphrase);
        this.database.close();
    }

    @Test
    public void fallbackWithoutPassphraseFailsAndPersistsNoKey() throws Exception {
        System.setProperty(PASS_PROPERTY, "");
        SettingRepository settings = new SettingRepository(this.database);
        Path credentials = this.directory.resolve("credentials");

        Assertions.assertThrows(IOException.class, new CreateStore(credentials, settings));
        Assertions.assertEquals("", settings.get("credential.password", ""));
    }

    @Test
    public void suppliedPassphraseUnlocksWithoutBeingPersisted() throws Exception {
        System.setProperty(PASS_PROPERTY, "user-supplied-passphrase");
        SettingRepository settings = new SettingRepository(this.database);
        Path credentials = this.directory.resolve("credentials");

        CredentialStore store = CredentialStoreFactory.create(credentials, settings);
        store.store("provider:test", "secret-value");
        Assertions.assertEquals("secret-value", store.read("provider:test"));
        Assertions.assertEquals("", settings.get("credential.password", ""));

        CredentialStore reopened = CredentialStoreFactory.create(credentials, settings);
        Assertions.assertEquals("secret-value", reopened.read("provider:test"));
        Assertions.assertEquals("", settings.get("credential.password", ""));
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    /** Named callback used because lambdas are prohibited by the project style. */
    private static final class CreateStore implements org.junit.jupiter.api.function.Executable {

        private final Path directory;
        private final SettingRepository settings;

        CreateStore(Path directoryValue, SettingRepository settingsValue) {
            this.directory = directoryValue;
            this.settings = settingsValue;
        }

        @Override
        public void execute() throws Throwable {
            CredentialStoreFactory.create(this.directory, this.settings);
        }
    }
}
