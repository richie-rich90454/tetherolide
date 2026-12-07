package com.tetherolide.provider.auth;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;

/** Account session that keeps only credential references, never raw token fields. */
public final class OAuthSession {

    private static final long EXPIRY_SKEW_MILLIS = 30000L;

    private final CredentialStore store;
    private final String accessRef;
    private final String refreshRef;
    private String tokenType;
    private long expiresAt;
    // Why: a session loaded from disk has no token response yet; its expiry is
    // unknown and must not be treated as already expired.
    private boolean expiryKnown;

    public OAuthSession(CredentialStore store, String accessRef, String refreshRef) {
        if (store == null) {
            throw new IllegalArgumentException("Credential store is required");
        }
        if (accessRef == null || accessRef.length() == 0) {
            throw new IllegalArgumentException("Access credential reference is required");
        }
        this.store = store;
        this.accessRef = accessRef;
        this.refreshRef = refreshRef == null ? "" : refreshRef;
        this.tokenType = "";
        this.expiresAt = 0L;
        this.expiryKnown = false;
    }

    public void save(TokenResponse response) throws IOException {
        if (response == null || response.getAccessToken().length() == 0) {
            throw new IOException("OAuth token response has no access token");
        }
        store.store(accessRef, response.getAccessToken());
        if (refreshRef.length() > 0 && response.getRefreshToken().length() > 0) {
            // Providers may omit the refresh token on rotation; keep the existing one.
            store.store(refreshRef, response.getRefreshToken());
        }
        this.tokenType = response.getTokenType();
        this.expiresAt = response.getExpiresAt();
        // A response without expires_in carries no usable expiry; retry until a 401.
        this.expiryKnown = response.getExpiresIn() > 0L;
    }

    public String accessToken() throws IOException {
        return store.read(accessRef);
    }

    public String refreshToken() throws IOException {
        if (refreshRef.length() == 0) {
            throw new OAuthException("missing_credentials",
                    "Refresh credential reference is not configured");
        }
        return store.read(refreshRef);
    }

    public TokenResponse refresh(OAuthConfig config) throws IOException {
        TokenResponse response = new TokenRefresh(config).refresh(refreshToken());
        save(response);
        return response;
    }

    public boolean isExpired() {
        return expiryKnown && System.currentTimeMillis() + EXPIRY_SKEW_MILLIS >= expiresAt;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public String getTokenType() {
        return tokenType;
    }

    public String getAccessRef() {
        return accessRef;
    }

    public String getRefreshRef() {
        return refreshRef;
    }

    public void clear() throws IOException {
        store.delete(accessRef);
        if (refreshRef.length() > 0) {
            store.delete(refreshRef);
        }
        this.tokenType = "";
        this.expiresAt = 0L;
        // A cleared session must look expired so callers re-authenticate.
        this.expiryKnown = true;
    }

    public String toString() {
        return "OAuthSession[accessRef=" + accessRef + ", refreshRef=" + refreshRef
                + ", expiresAt=" + expiresAt + "]";
    }
}
