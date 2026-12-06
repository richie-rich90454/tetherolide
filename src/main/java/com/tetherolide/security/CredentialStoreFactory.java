package com.tetherolide.security;

import com.tetherolide.storage.SettingRepository;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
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
        String password = settings.get("credential.password", "");
        boolean hasEncryptedFiles = hasCredentialFiles(directory);
        if (hasEncryptedFiles && password.length() == 0) {
            throw new IOException("Encrypted credentials exist but their unlock key is unavailable");
        }
        if ("encrypted".equalsIgnoreCase(
                System.getProperty("tetherolide.credential-store", ""))) {
            return createEncryptedFallback(directory, settings, password);
        }
        NativeCredentialStore nativeStore = createNativeStore();
        if (nativeStore != null) {
            try {
                nativeStore.list();
            } catch (IOException unavailable) {
                nativeStore = null;
            }
        }
        if (nativeStore == null) {
            return createEncryptedFallback(directory, settings, password);
        }
        if (!hasEncryptedFiles) {
            if (password.length() > 0) {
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

    private static CredentialStore createEncryptedFallback(Path directory,
            SettingRepository settings, String savedPassword) throws IOException {
        String password = savedPassword;
        if (password.length() == 0) {
            byte[] randomBytes = new byte[32];
            new SecureRandom().nextBytes(randomBytes);
            try {
                password = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
            } finally {
                Arrays.fill(randomBytes, (byte) 0);
            }
            settings.put("credential.password", password);
        }
        char[] passwordChars = password.toCharArray();
        try {
            return new EncryptedCredentialStore(directory, passwordChars);
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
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
            return null;
        } catch (RuntimeException unavailable) {
            return null;
        }
        return null;
    }
}
