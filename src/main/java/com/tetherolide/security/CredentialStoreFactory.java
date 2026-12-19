package com.tetherolide.security;

import com.tetherolide.storage.SettingRepository;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Selects a platform vault and migrates existing encrypted credentials without data loss. */
public final class CredentialStoreFactory {

    private CredentialStoreFactory() {
    }

    public static CredentialStore create(Path directory, SettingRepository settings)
            throws IOException {
        if (directory == null || settings == null) {
            throw new IllegalArgumentException("Credential directory and settings are required");
        }
        String savedPassword = settings.get("credential.password", "");
        // Why: a generated key must never be written next to the ciphertext; the
        // fallback only unlocks with a key the OS vault holds or the user supplies.
        String password = savedPassword.length() > 0 ? savedPassword : userPassphrase();
        boolean hasEncryptedFiles = hasCredentialFiles(directory);
        if (hasEncryptedFiles && password.length() == 0) {
            throw new IOException("Encrypted credentials exist but their unlock key is unavailable");
        }
        if ("encrypted".equalsIgnoreCase(
                System.getProperty("tetherolide.credential-store", ""))) {
            return createEncryptedFallback(directory, password);
        }
        NativeCredentialStore nativeStore = nativeVault();
        if (nativeStore == null) {
            return createEncryptedFallback(directory, password);
        }
        if (!hasEncryptedFiles) {
            if (savedPassword.length() > 0) {
                settings.put("credential.password", "");
            }
            return nativeStore;
        }
        EncryptedCredentialStore fallback = new EncryptedCredentialStore(directory,
                password.toCharArray());
        return migrate(directory, settings, nativeStore, fallback);
    }

    static CredentialStore migrate(Path directory, SettingRepository settings,
            NativeCredentialStore nativeStore, EncryptedCredentialStore fallback)
            throws IOException {
        List<String> references;
        try {
            references = fallback.list();
            for (int index = 0; index < references.size(); index++) {
                String reference = references.get(index);
                String secret = fallback.read(reference);
                nativeStore.store(reference, secret);
                if (!secret.equals(nativeStore.read(reference))) {
                    throw new IOException("Native credential migration verification failed");
                }
            }
            for (int index = 0; index < references.size(); index++) {
                fallback.delete(references.get(index));
            }
            if (!fallback.list().isEmpty()) {
                return new CompositeCredentialStore(nativeStore, fallback, directory, settings);
            }
            Files.deleteIfExists(directory);
            settings.put("credential.password", "");
            return nativeStore;
        } catch (IOException migrationFailed) {
            return new CompositeCredentialStore(nativeStore, fallback, directory, settings);
        }
    }

    private static CredentialStore createEncryptedFallback(Path directory, String password)
            throws IOException {
        if (password == null || password.length() == 0) {
            throw new IOException("The OS credential vault is unavailable. Set "
                    + "TETHEROLIDE_CREDENTIAL_PASSPHRASE or -Dtetherolide.credential-passphrase "
                    + "to unlock encrypted credentials; the passphrase is never saved.");
        }
        char[] passwordChars = password.toCharArray();
        try {
            return new EncryptedCredentialStore(directory, passwordChars);
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
    }

    /** Reads an operator-supplied passphrase that is never written to settings. */
    private static String userPassphrase() {
        String value = System.getProperty("tetherolide.credential-passphrase");
        if (value == null) {
            value = System.getenv("TETHEROLIDE_CREDENTIAL_PASSPHRASE");
        }
        return value == null ? "" : value;
    }

    private static boolean hasCredentialFiles(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.cred");
        try {
            return files.iterator().hasNext();
        } finally {
            files.close();
        }
    }

    /**
     * Returns the operating-system vault alone, or null when it is unavailable.
     * Never falls back to the settings-backed encrypted store: the database key
     * must not depend on a database that it unlocks.
     */
    public static NativeCredentialStore nativeVault() {
        NativeCredentialStore store = createNativeStore();
        if (store == null) {
            return null; // why: no native store could be created
        }
        try {
            store.list();
        } catch (IOException unavailable) {
            return null; // why: the native store is unusable
        }
        return store;
    }

    private static NativeCredentialStore createNativeStore() {
        String operatingSystem = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (operatingSystem.indexOf("win") >= 0) {
                return new WindowsCredentialManagerStore();
            }
            if (operatingSystem.indexOf("mac") >= 0 || operatingSystem.indexOf("darwin") >= 0) {
                return new MacKeychainCredentialStore();
            }
            if (operatingSystem.indexOf("linux") >= 0) {
                return new LinuxSecretServiceCredentialStore();
            }
        } catch (LinkageError unavailable) {
            return null; // why: the platform backend is unavailable
        } catch (RuntimeException unavailable) {
            return null; // why: the platform backend is unavailable
        }
        return null; // why: no platform backend matched
    }
}
