package com.tetherolide.security;

import java.io.IOException;

/** Indicates that a credential reference has no stored value. */
public final class CredentialNotFoundException extends IOException {

    private static final long serialVersionUID = 1L;

    public CredentialNotFoundException() {
        super("Credential reference not found");
    }
}
