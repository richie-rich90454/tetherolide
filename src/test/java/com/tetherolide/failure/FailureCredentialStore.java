package com.tetherolide.failure;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Fake credential store with one valid secret and one deliberately expired reference. */
public final class FailureCredentialStore implements CredentialStore {

    public static final String EXPIRED = "expired-ref";

    private final HashMap<String, String> secrets = new HashMap<String, String>();

    public FailureCredentialStore(String reference, String secret) {
        this.secrets.put(reference, secret);
    }

    public void store(String reference, String secret) {
        this.secrets.put(reference, secret);
    }

    public String read(String reference) throws IOException {
        if (EXPIRED.equals(reference) || !this.secrets.containsKey(reference)) {
            // Expired references report only the reference's status, never its former value.
            throw new IOException("Credential reference not found");
        }
        return this.secrets.get(reference);
    }

    public void delete(String reference) {
        this.secrets.remove(reference);
    }

    public List<String> list() {
        return new ArrayList<String>(this.secrets.keySet());
    }
}
