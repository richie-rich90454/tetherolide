package com.tetherolide.mcp.http;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;

/** Named token source that resolves references from a credential store. */
public final class CredentialTokenSource implements TokenSource {

    private final CredentialStore credentials;

    public CredentialTokenSource(CredentialStore credentialsValue) {
        this.credentials = credentialsValue;
    }

    public String token(String reference) throws IOException {
        if (credentials == null || reference == null || reference.length() == 0) {
            return "";
        }
        // Read each time so rotated credentials are used and nothing is cached here.
        String value = credentials.read(reference);
        if (value == null) {
            return "";
        }
        return value;
    }
}
