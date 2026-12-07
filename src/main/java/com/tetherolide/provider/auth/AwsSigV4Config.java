package com.tetherolide.provider.auth;

import com.tetherolide.provider.Json;
import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.Map;

/**
 * Profile metadata for AWS Signature Version 4:
 * {@code {"signing":"aws-sigv4","region":"us-east-1","service":"bedrock",
 * "accessKeyRef":"...","secretKeyRef":"...","sessionTokenRef":"..."}}.
 * Only references are kept; keys are read from the credential store on demand.
 */
public final class AwsSigV4Config {

    public static final String SIGNING = "aws-sigv4";

    private final boolean enabled;
    private final String region;
    private final String service;
    private final String accessKeyRef;
    private final String secretKeyRef;
    private final String sessionTokenRef;

    private AwsSigV4Config(boolean enabled, String region, String service, String accessKeyRef,
            String secretKeyRef, String sessionTokenRef) {
        this.enabled = enabled;
        this.region = region;
        this.service = service;
        this.accessKeyRef = accessKeyRef;
        this.secretKeyRef = secretKeyRef;
        this.sessionTokenRef = sessionTokenRef;
    }

    /** Parses metadata; anything that is not a complete aws-sigv4 declaration is disabled. */
    public static AwsSigV4Config fromMetadata(String metadataJson) {
        if (metadataJson == null || metadataJson.length() == 0) {
            return disabled();
        }
        Map<String, String> fields;
        try {
            fields = Json.object(metadataJson);
        } catch (IOException malformed) {
            return disabled();
        }
        boolean enabled = SIGNING.equals(fields.get("signing"));
        return new AwsSigV4Config(enabled, value(fields, "region"), value(fields, "service"),
                value(fields, "accessKeyRef"), value(fields, "secretKeyRef"),
                value(fields, "sessionTokenRef"));
    }

    public static AwsSigV4Config disabled() {
        return new AwsSigV4Config(false, "", "", "", "", "");
    }

    /** Reads the referenced credentials and returns a ready signer. */
    public AwsSignatureV4 signer(CredentialStore store) throws IOException {
        if (!this.enabled) {
            throw new IOException("AWS SigV4 signing is not configured for this profile");
        }
        if (store == null) {
            throw new IOException("Credential store is required for AWS SigV4 signing");
        }
        String accessKey = read(store, this.accessKeyRef, "access key");
        String secretKey = read(store, this.secretKeyRef, "secret key");
        String sessionToken = this.sessionTokenRef.length() == 0 ? ""
                : read(store, this.sessionTokenRef, "session token");
        return new AwsSignatureV4(accessKey, secretKey, sessionToken, this.region, this.service);
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public String getRegion() {
        return this.region;
    }

    public String getService() {
        return this.service;
    }

    public String getAccessKeyRef() {
        return this.accessKeyRef;
    }

    public String getSecretKeyRef() {
        return this.secretKeyRef;
    }

    public String getSessionTokenRef() {
        return this.sessionTokenRef;
    }

    public String toString() {
        return "AwsSigV4Config[enabled=" + this.enabled + ", region=" + this.region
                + ", service=" + this.service + "]";
    }

    private static String read(CredentialStore store, String reference, String label)
            throws IOException {
        if (reference.length() == 0) {
            throw new IOException("AWS SigV4 " + label + " reference is missing");
        }
        String value = store.read(reference);
        if (value == null || value.length() == 0) {
            throw new IOException("AWS SigV4 " + label + " is empty");
        }
        return value;
    }

    private static String value(Map<String, String> fields, String name) {
        String text = fields.get(name);
        return text == null ? "" : text;
    }
}
