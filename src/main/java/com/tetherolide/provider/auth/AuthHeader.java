package com.tetherolide.provider.auth;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.util.Map;

/**
 * Authentication header declared by a provider profile. Header names are
 * restricted to a safe allow-list so metadata can never inject an arbitrary
 * request header, and the secret is only ever placed in the header value.
 */
public final class AuthHeader {

    public static final String AUTHORIZATION = "Authorization";

    private static final String METADATA_NAME = "authHeader";
    private static final String METADATA_PREFIX = "authHeaderPrefix";
    private static final String METADATA_CREDENTIAL_REF = "authHeaderCredentialRef";
    private static final String BEARER_PREFIX = "Bearer ";

    private static final String[] SAFE_NAMES = {
        AUTHORIZATION, "x-api-key", "x-goog-api-key", "api-key",
        "x-auth-token", "x-api-token", "x-access-token"
    };

    private final String name;
    private final String prefix;
    private final String credentialRef;

    private AuthHeader(String name, String prefix, String credentialRef) {
        this.name = name;
        this.prefix = prefix == null ? "" : prefix;
        this.credentialRef = credentialRef == null ? "" : credentialRef;
    }

    /** Builds a header with the conventional prefix for its name. */
    public static AuthHeader of(String name) {
        String safe = requireSafeName(name);
        return new AuthHeader(safe, defaultPrefix(safe), "");
    }

    public static AuthHeader of(String name, String prefix) {
        return new AuthHeader(requireSafeName(name), prefix, "");
    }

    /**
     * Reads {@code authHeader}, {@code authHeaderPrefix} and
     * {@code authHeaderCredentialRef} from profile or account metadata.
     */
    public static AuthHeader fromMetadata(String metadataJson, String fallbackName) {
        String name = fallbackName;
        String prefix = null;
        String credentialRef = "";
        if (metadataJson != null && metadataJson.length() > 0) {
            try {
                Map<String, String> fields = Json.object(metadataJson);
                String declaredName = fields.get(METADATA_NAME);
                if (declaredName != null && declaredName.length() > 0) {
                    name = declaredName;
                }
                prefix = fields.get(METADATA_PREFIX);
                String declaredRef = fields.get(METADATA_CREDENTIAL_REF);
                if (declaredRef != null) {
                    credentialRef = declaredRef;
                }
            } catch (IOException malformedMetadata) {
                // Why: malformed metadata must not weaken the default header.
                name = fallbackName;
            }
        }
        String safe = requireSafeName(name);
        String effectivePrefix = prefix == null ? defaultPrefix(safe) : prefix;
        return new AuthHeader(safe, effectivePrefix, credentialRef);
    }

    /**
     * Returns the name when it is on the allow-list. Anything else, including
     * line breaks or hop-by-hop headers, is rejected.
     */
    public static String requireSafeName(String name) {
        String candidate = name == null ? "" : name.trim();
        for (int index = 0; index < SAFE_NAMES.length; index++) {
            if (SAFE_NAMES[index].equalsIgnoreCase(candidate)) {
                return SAFE_NAMES[index];
            }
        }
        throw new IllegalArgumentException("Unsupported authentication header");
    }

    /** Header value for a secret; never call this with a URL. */
    public String value(String secret) {
        String text = secret == null ? "" : secret;
        return this.prefix + text;
    }

    public String getName() {
        return this.name;
    }

    public String getPrefix() {
        return this.prefix;
    }

    /** Optional credential reference; empty means the account's own reference. */
    public String getCredentialRef() {
        return this.credentialRef;
    }

    public String toString() {
        return "AuthHeader[name=" + this.name + ", prefixConfigured="
                + (this.prefix.length() > 0) + "]";
    }

    private static String defaultPrefix(String name) {
        return AUTHORIZATION.equals(name) ? BEARER_PREFIX : "";
    }
}
