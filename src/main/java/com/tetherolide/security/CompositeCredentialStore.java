package com.tetherolide.security;

import com.tetherolide.storage.SettingRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keeps encrypted legacy credentials available while native migration is incomplete. */
final class CompositeCredentialStore implements CredentialStore {

    private final NativeCredentialStore nativeStore;
    private final EncryptedCredentialStore fallback;
    private final Path fallbackDirectory;
    private final SettingRepository settings;

    CompositeCredentialStore(NativeCredentialStore nativeValue,
            EncryptedCredentialStore fallbackValue, Path directory,
            SettingRepository settingsValue) {
        if (nativeValue == null || fallbackValue == null || directory == null
                || settingsValue == null) {
            throw new IllegalArgumentException("Credential stores and migration state are required");
        }
        this.nativeStore = nativeValue;
        this.fallback = fallbackValue;
        this.fallbackDirectory = directory;
        this.settings = settingsValue;
    }

    public synchronized void store(String reference, String secret) throws IOException {
        fallback.store(reference, secret);
        try {
            nativeStore.store(reference, secret);
            fallback.delete(reference);
            clearFallbackKeyWhenEmpty();
        } catch (IOException unavailable) {
            // The encrypted store remains the source of truth until native storage recovers.
        }
    }

    public synchronized String read(String reference) throws IOException {
        try {
            String secret = fallback.read(reference);
            try {
                nativeStore.store(reference, secret);
                fallback.delete(reference);
                clearFallbackKeyWhenEmpty();
            } catch (IOException unavailable) {
                // Return the verified encrypted value and retain it for the next attempt.
            }
            return secret;
        } catch (CredentialNotFoundException missingFromFallback) {
            return nativeStore.read(reference);
        }
    }

    public synchronized void delete(String reference) throws IOException {
        String fallbackSecret = null;
        boolean hadFallback = true;
        try {
            fallbackSecret = fallback.read(reference);
        } catch (CredentialNotFoundException missingFromFallback) {
            hadFallback = false;
        }
        if (hadFallback) {
            fallback.delete(reference);
        }
        try {
            nativeStore.delete(reference);
        } catch (IOException failure) {
            if (hadFallback) {
                try {
                    fallback.store(reference, fallbackSecret);
                } catch (IOException restoreFailure) {
                    failure.addSuppressed(restoreFailure);
                }
            }
            throw failure;
        }
        clearFallbackKeyWhenEmpty();
    }

    public synchronized List<String> list() throws IOException {
        Set<String> references = new HashSet<String>(fallback.list());
        references.addAll(nativeStore.list());
        ArrayList<String> result = new ArrayList<String>(references);
        Collections.sort(result);
        return result;
    }

    private void clearFallbackKeyWhenEmpty() {
        try {
            if (fallback.list().isEmpty()) {
                Files.deleteIfExists(fallbackDirectory);
                settings.put("credential.password", "");
            }
        } catch (IOException ignored) {
            // Keep the key while any fallback data might remain.
        }
    }
}
