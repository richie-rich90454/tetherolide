package com.tetherolide.provider.auth;

import java.io.IOException;
import java.net.URI;

/** Authorization Code flow with optional S256 PKCE, using only standard parameters. */
public final class AuthorizationCodeFlow {

    private final OAuthConfig config;

    public AuthorizationCodeFlow(OAuthConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("OAuth configuration is required");
        }
        this.config = config;
    }

    public String authorizationUrl(String state, String codeVerifier) throws IOException {
        return authorizationUrl(state, codeVerifier, config.getRedirectUri());
    }

    /**
     * Builds the authorization URL for an explicit redirect URI. A loopback
     * listener supplies its own ephemeral URI instead of the configured one.
     */
    public String authorizationUrl(String state, String codeVerifier, String redirectUri)
            throws IOException {
        String endpoint = config.getAuthorizeUrl();
        if (endpoint.length() == 0) {
            throw new IOException("OAuth authorization endpoint is not configured");
        }
        OAuthForms form = new OAuthForms();
        form.add("response_type", "code");
        form.add("client_id", config.getClientId());
        if (redirectUri != null && redirectUri.length() > 0) {
            form.add("redirect_uri", redirectUri);
        }
        if (config.getScopes().length() > 0) {
            form.add("scope", config.getScopes());
        }
        if (state != null && state.length() > 0) {
            form.add("state", state);
        }
        if (config.isUsePkce()) {
            form.add("code_challenge", Pkce.challenge(codeVerifier));
            form.add("code_challenge_method", "S256");
        }
        String separator = endpoint.indexOf('?') < 0 ? "?" : "&";
        String target = endpoint + separator + form.body();
        try {
            URI.create(target);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid OAuth authorization URL", invalid);
        }
        return target;
    }

    public TokenResponse exchange(String code, String codeVerifier) throws IOException {
        return exchange(code, codeVerifier, config.getRedirectUri());
    }

    /** Exchanges a code for an explicit redirect URI, matching the authorization request. */
    public TokenResponse exchange(String code, String codeVerifier, String redirectUri)
            throws IOException {
        if (code == null || code.length() == 0) {
            throw new IOException("Authorization code is missing");
        }
        OAuthForms form = new OAuthForms();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        if (redirectUri != null && redirectUri.length() > 0) {
            form.add("redirect_uri", redirectUri);
        }
        if (config.getClientId().length() > 0) {
            form.add("client_id", config.getClientId());
        }
        if (config.isUsePkce()) {
            if (codeVerifier == null || codeVerifier.length() == 0) {
                throw new IOException("PKCE verifier is missing");
            }
            form.add("code_verifier", codeVerifier);
        }
        return TokenEndpoint.post(config.getTokenUrl(), form.body());
    }
}
