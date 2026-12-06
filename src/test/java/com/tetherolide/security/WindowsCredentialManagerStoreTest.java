package com.tetherolide.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

@EnabledOnOs(OS.WINDOWS)
class WindowsCredentialManagerStoreTest {

    @Test
    void roundTripsASecretInTheCurrentWindowsUserVault() throws IOException {
        WindowsCredentialManagerStore store = new WindowsCredentialManagerStore();
        String reference = "native-test-" + UUID.randomUUID().toString();
        String secret = "test-token-秘密";
        try {
            store.store(reference, secret);
            assertEquals(secret, store.read(reference));
            List<String> references = store.list();
            assertTrue(references.contains(reference));
        } finally {
            store.delete(reference);
        }
        assertFalse(store.list().contains(reference));
        assertThrows(CredentialNotFoundException.class, new MissingCredentialRead(store, reference));
    }

    @Test
    void rejectsCredentialBlobsBeyondTheWindowsLimit() throws IOException {
        WindowsCredentialManagerStore store = new WindowsCredentialManagerStore();
        String reference = "native-size-test-" + UUID.randomUUID().toString();
        StringBuilder oversized = new StringBuilder();
        for (int index = 0; index < 2561; index++) {
            oversized.append('x');
        }
        assertThrows(IOException.class, new OversizedCredentialWrite(store, reference,
                oversized.toString()));
        assertThrows(CredentialNotFoundException.class,
                new MissingCredentialRead(store, reference));
    }

    private static final class MissingCredentialRead
            implements org.junit.jupiter.api.function.Executable {
        private final WindowsCredentialManagerStore store;
        private final String reference;

        MissingCredentialRead(WindowsCredentialManagerStore storeValue, String referenceValue) {
            this.store = storeValue;
            this.reference = referenceValue;
        }

        public void execute() throws Throwable {
            store.read(reference);
        }
    }

    private static final class OversizedCredentialWrite
            implements org.junit.jupiter.api.function.Executable {
        private final WindowsCredentialManagerStore store;
        private final String reference;
        private final String secret;

        OversizedCredentialWrite(WindowsCredentialManagerStore storeValue,
                String referenceValue, String secretValue) {
            this.store = storeValue;
            this.reference = referenceValue;
            this.secret = secretValue;
        }

        public void execute() throws Throwable {
            store.store(reference, secret);
        }
    }
}
