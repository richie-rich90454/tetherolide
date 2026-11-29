package com.tetherolide.provider.auth;

import java.io.IOException;

/** Refresh Token grant; tokens are passed in and out but never stored or logged here. */
public final class TokenRefresh {

    private final OAuthConfig config;

    public TokenRefresh(OAuthConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("OAuth configuration is required");
        }
        this.config = config;
    }

    public TokenResponse refresh(String refreshToken) throws IOException {
        if (refreshToken == null || refreshToken.length() == 0) {
            throw new IOException("Refresh token is missing");
        }
        OAuthForms form = new OAuthForms();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        if (config.getClientId().length() > 0) {
            form.add("client_id", config.getClientId());
        }
        return TokenEndpoint.post(config.getTokenUrl(), form.body());
    }
}
