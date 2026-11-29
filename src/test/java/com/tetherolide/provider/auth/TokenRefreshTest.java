package com.tetherolide.provider.auth;

import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Refresh Token grant form, token rotation and error normalization. */
public final class TokenRefreshTest {

    @Test
    public void refreshPostsOfficialGrantAndReturnsRotatedTokens() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.responseBody = "{\"access_token\":\"new-access-secret\","
                + "\"refresh_token\":\"new-refresh-secret\",\"token_type\":\"Bearer\","
                + "\"expires_in\":7200}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(server.baseUrl() + "/token");
            config.setClientId("client-1");
            TokenResponse response = new TokenRefresh(config).refresh("old-refresh-secret");
            Assertions.assertEquals("new-access-secret", response.getAccessToken());
            Assertions.assertEquals("new-refresh-secret", response.getRefreshToken());
            Assertions.assertEquals(7200L, response.getExpiresIn());
            Assertions.assertEquals("refresh_token",
                    AuthTestSupport.value(handler.body, "grant_type"));
            Assertions.assertEquals("old-refresh-secret",
                    AuthTestSupport.value(handler.body, "refresh_token"));
            Assertions.assertEquals("client-1", AuthTestSupport.value(handler.body, "client_id"));
        } finally {
            server.close();
        }
    }

    @Test
    public void refreshErrorsNeverIncludeTheRefreshToken() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.status = 400;
        handler.responseBody = "{\"error\":\"invalid_grant\","
                + "\"error_description\":\"old-refresh-secret was rejected\"}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(server.baseUrl() + "/token");
            try {
                new TokenRefresh(config).refresh("old-refresh-secret");
                Assertions.fail("Expected the refresh request to fail");
            } catch (OAuthException rejected) {
                Assertions.assertEquals("invalid_grant", rejected.getCode());
                Assertions.assertFalse(rejected.getMessage().contains("old-refresh-secret"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void missingRefreshTokenIsRejectedLocally() {
        try {
            new TokenRefresh(new OAuthConfig()).refresh("");
            Assertions.fail("Expected a missing refresh token to be rejected");
        } catch (IOException missing) {
            Assertions.assertTrue(missing.getMessage().contains("Refresh token is missing"));
        }
    }
}
