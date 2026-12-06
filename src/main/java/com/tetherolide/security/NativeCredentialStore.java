package com.tetherolide.security;

/** Credential-store contract implemented by platform-native operating-system vaults. */
public interface NativeCredentialStore extends CredentialStore {

    /** Returns a user-facing platform name without exposing native error details. */
    String platformName();
}
