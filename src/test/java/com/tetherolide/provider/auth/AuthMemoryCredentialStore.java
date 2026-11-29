package com.tetherolide.provider.auth;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** In-memory credential store for deterministic session tests. */
final class AuthMemoryCredentialStore implements CredentialStore {

    private final HashMap<String, String> secrets = new HashMap<String, String>();

    public void store(String reference, String secret) throws IOException {
        secrets.put(reference, secret);
    }

    public String read(String reference) throws IOException {
        String secret = secrets.get(reference);
        if (secret == null) {
            throw new IOException("Unknown credential reference");
        }
        return secret;
    }

    public void delete(String reference) throws IOException {
        secrets.remove(reference);
    }

    public List<String> list() throws IOException {
        return new ArrayList<String>(secrets.keySet());
    }
}
