package com.tetherolide.provider.auth;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Header allow-listing, metadata mapping and secret placement. */
public final class AuthHeaderTest {

    @Test
    public void authorizationUsesBearerAndOtherHeadersStayRaw() {
        AuthHeader authorization = AuthHeader.of("Authorization");
        Assertions.assertEquals("Authorization", authorization.getName());
        Assertions.assertEquals("Bearer secret-value", authorization.value("secret-value"));

        AuthHeader apiKey = AuthHeader.of("x-goog-api-key");
        Assertions.assertEquals("x-goog-api-key", apiKey.getName());
        Assertions.assertEquals("secret-value", apiKey.value("secret-value"));
        Assertions.assertFalse(apiKey.value("secret-value").contains("Bearer"));
    }

    @Test
    public void metadataMapsHeaderNamePrefixAndCredentialReference() {
        AuthHeader mapped = AuthHeader.fromMetadata(
                "{\"authHeader\":\"x-api-key\",\"authHeaderCredentialRef\":\"shared-key\"}",
                "Authorization");
        Assertions.assertEquals("x-api-key", mapped.getName());
        Assertions.assertEquals("shared-key", mapped.getCredentialRef());
        Assertions.assertEquals("raw-secret", mapped.value("raw-secret"));

        AuthHeader prefixed = AuthHeader.fromMetadata(
                "{\"authHeader\":\"Authorization\",\"authHeaderPrefix\":\"Token \"}",
                "x-api-key");
        Assertions.assertEquals("Authorization", prefixed.getName());
        Assertions.assertEquals("Token raw-secret", prefixed.value("raw-secret"));
    }

    @Test
    public void malformedMetadataFallsBackToTheDefaultHeader() {
        AuthHeader header = AuthHeader.fromMetadata("not-json", "Authorization");
        Assertions.assertEquals("Authorization", header.getName());
        Assertions.assertEquals("Bearer value", header.value("value"));
    }

    @Test
    public void unsafeHeaderNamesAreRejected() {
        assertRejected("Host");
        assertRejected("Content-Length");
        assertRejected("x-api-key\r\nX-Injected");
        assertRejected("");
        assertRejected(null);
    }

    @Test
    public void toStringDoesNotContainTheSecret() {
        AuthHeader header = AuthHeader.of("Authorization");
        Assertions.assertFalse(header.toString().contains("super-secret"));
    }

    private static void assertRejected(String name) {
        try {
            AuthHeader.of(name);
            Assertions.fail("Expected header name to be rejected: " + name);
        } catch (IllegalArgumentException expected) {
            Assertions.assertFalse(expected.getMessage().contains("Injected"));
        }
    }
}
