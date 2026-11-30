package com.tetherolide.provider.compatibility;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** In-memory fixture secret store; fixture values are never printed. */
final class FixtureCredentialStore implements CredentialStore {

    private final HashMap<String, String> secrets = new HashMap<String, String>();

    FixtureCredentialStore() {
        secrets.put("fixture-key", "fixture-value");
    }

    public void store(String reference, String secret) throws IOException {
        secrets.put(reference, secret);
    }

    public String read(String reference) throws IOException {
        String secret = secrets.get(reference);
        if (secret == null) {
            throw new IOException("Unknown fixture credential reference");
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
