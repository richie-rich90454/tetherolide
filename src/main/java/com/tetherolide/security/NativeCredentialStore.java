package com.tetherolide.security;

/** Hook only: no Windows, macOS or Linux native backend is implemented. */
public interface NativeCredentialStore extends CredentialStore {

    String platformName();
}
