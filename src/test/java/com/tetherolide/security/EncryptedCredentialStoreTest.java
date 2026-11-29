package com.tetherolide.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EncryptedCredentialStoreTest {

    @Test
    void roundTripsAndNeverWritesPlaintext(@TempDir Path directory) throws IOException {
        EncryptedCredentialStore store = new EncryptedCredentialStore(
                directory, "correct-password".toCharArray());
        store.store("account-1", "sk-super-secret-123");
        assertEquals("sk-super-secret-123", store.read("account-1"));
        List<String> references = store.list();
        assertEquals(1, references.size());
        assertEquals("account-1", references.get(0));
        boolean foundFile = false;
        DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.cred");
        try {
            for (Path file : files) {
                foundFile = true;
                assertFalse(file.getFileName().toString().contains("account-1"));
                String raw = new String(Files.readAllBytes(file),
                        StandardCharsets.ISO_8859_1);
                assertFalse(raw.contains("sk-super-secret-123"));
            }
        } finally {
            files.close();
        }
        assertTrue(foundFile);
        store.delete("account-1");
        boolean missing = false;
        try {
            store.read("account-1");
        } catch (IOException expected) {
            missing = true;
        }
        assertTrue(missing);
        assertEquals(0, store.list().size());
    }

    @Test
    void wrongPasswordCannotDecrypt(@TempDir Path directory) throws IOException {
        EncryptedCredentialStore original = new EncryptedCredentialStore(
                directory, "right-password".toCharArray());
        original.store("ref-1", "secret-value");
        EncryptedCredentialStore wrong = new EncryptedCredentialStore(
                directory, "wrong-password".toCharArray());
        boolean failed = false;
        try {
            wrong.read("ref-1");
        } catch (IOException expected) {
            failed = true;
        }
        assertTrue(failed);
    }
}
