package com.tetherolide.app;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.DatabaseEncryption;
import com.tetherolide.storage.DatabaseKey;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the composition root resolves the database key before opening. */
public final class AppStateEncryptionTest {

    @TempDir
    Path directory;

    private String savedPassphrase;

    @BeforeEach
    public void setUp() {
        this.savedPassphrase = System.getProperty(DatabaseKey.PASSPHRASE_PROPERTY);
        System.clearProperty(DatabaseKey.PASSPHRASE_PROPERTY);
    }

    @AfterEach
    public void tearDown() {
        if (this.savedPassphrase == null) {
            System.clearProperty(DatabaseKey.PASSPHRASE_PROPERTY);
        } else {
            System.setProperty(DatabaseKey.PASSPHRASE_PROPERTY, this.savedPassphrase);
        }
    }

    @Test
    public void explicitKeyOpensAnEncryptedDatabaseAndReportsStatus() throws Exception {
        DatabaseKey key = new DatabaseKey("app state passphrase".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        AppState state = AppState.create(this.directory, key);
        try {
            Assertions.assertTrue(state.databaseEncryptionStatus().contains("AES"),
                    state.databaseEncryptionStatus());
            Assertions.assertTrue(state.databaseEncryptionStatus().contains("passphrase"),
                    state.databaseEncryptionStatus());
            Assertions.assertTrue(DatabaseEncryption.exists(this.directory));
        } finally {
            state.close();
        }

        DatabaseKey reopen = new DatabaseKey("app state passphrase".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        AppState second = AppState.create(this.directory, reopen);
        try {
            Assertions.assertTrue(second.getDiagnostics().sample()
                    .getDatabaseEncryptionStatus().contains("AES"));
        } finally {
            second.close();
        }
    }

    @Test
    public void startupFailsWhenTheMarkerHasNoAvailableKey() throws Exception {
        DatabaseKey original = new DatabaseKey(DatabaseKey.randomKey(),
                DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, original.duplicate());
        try {
            database.migrate();
        } finally {
            database.close();
        }
        DatabaseEncryption.write(this.directory, original.reference(), original.keyId());
        try {
            Assertions.assertThrows(Exception.class, new CreateWithoutKey(this.directory));
            Assertions.assertTrue(DatabaseEncryption.exists(this.directory),
                    "A failed startup must not downgrade or delete the marker");
        } finally {
            original.close();
        }
    }

    private static final class CreateWithoutKey implements org.junit.jupiter.api.function.Executable {

        private final Path directory;

        CreateWithoutKey(Path directory) {
            this.directory = directory;
        }

        public void execute() throws Throwable {
            AppState state = AppState.create(this.directory);
            state.close();
        }
    }
}
