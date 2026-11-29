package com.tetherolide.security;

import java.io.IOException;
import java.util.List;

/** Stores secrets by logical reference so credentials never enter application records. */
public interface CredentialStore {

    void store(String reference, String secret) throws IOException;

    String read(String reference) throws IOException;

    void delete(String reference) throws IOException;

    List<String> list() throws IOException;
}
