package com.tetherolide.provider.auth;

import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Authorization URL construction and authorization code exchange against a local server. */
public final class AuthorizationCodeFlowTest {

    @Test
    public void authorizationUrlUsesOfficialParameters() throws IOException {
        OAuthConfig config = new OAuthConfig("https://example.test/authorize",
                "https://example.test/token", "client-1", "http://localhost/callback",
                "openid profile", true);
        String verifier = Pkce.createVerifier();
        String url = new AuthorizationCodeFlow(config).authorizationUrl("state-1", verifier);
        Assertions.assertTrue(url.startsWith("https://example.test/authorize?"));
        String query = url.substring(url.indexOf('?') + 1);
        Assertions.assertEquals("code", AuthTestSupport.value(query, "response_type"));
        Assertions.assertEquals("client-1", AuthTestSupport.value(query, "client_id"));
        Assertions.assertEquals("http://localhost/callback",
                AuthTestSupport.value(query, "redirect_uri"));
        Assertions.assertEquals("openid profile", AuthTestSupport.value(query, "scope"));
        Assertions.assertEquals("state-1", AuthTestSupport.value(query, "state"));
        Assertions.assertEquals(Pkce.challenge(verifier),
                AuthTestSupport.value(query, "code_challenge"));
        Assertions.assertEquals("S256", AuthTestSupport.value(query, "code_challenge_method"));
    }

    @Test
    public void authorizationUrlOmitsPkceWhenDisabled() throws IOException {
        OAuthConfig config = new OAuthConfig("https://example.test/authorize",
                "https://example.test/token", "client-1", "", "", false);
        String url = new AuthorizationCodeFlow(config).authorizationUrl("", null);
        String query = url.substring(url.indexOf('?') + 1);
        Assertions.assertFalse(AuthTestSupport.contains(query, "code_challenge"));
        Assertions.assertFalse(AuthTestSupport.contains(query, "code_challenge_method"));
    }

    @Test
    public void exchangePostsFormAndParsesTokenResponse() throws IOException {
        String token = "access-secret-123";
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.responseBody = "{\"access_token\":\"" + token
                + "\",\"refresh_token\":\"refresh-secret-456\",\"token_type\":\"Bearer\","
                + "\"expires_in\":3600}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(server.baseUrl() + "/token");
            config.setClientId("client-1");
            config.setRedirectUri("http://localhost/callback");
            String verifier = Pkce.createVerifier();
            TokenResponse response = new AuthorizationCodeFlow(config)
                    .exchange("code-1", verifier);
            Assertions.assertEquals(token, response.getAccessToken());
            Assertions.assertEquals("refresh-secret-456", response.getRefreshToken());
            Assertions.assertEquals("Bearer", response.getTokenType());
            Assertions.assertEquals(3600L, response.getExpiresIn());
            Assertions.assertTrue(response.getExpiresAt() > System.currentTimeMillis());
            Assertions.assertEquals("POST", handler.method);
            Assertions.assertTrue(handler.contentType.startsWith("application/x-www-form-urlencoded"));
            Assertions.assertEquals("authorization_code",
                    AuthTestSupport.value(handler.body, "grant_type"));
            Assertions.assertEquals("code-1", AuthTestSupport.value(handler.body, "code"));
            Assertions.assertEquals(verifier, AuthTestSupport.value(handler.body, "code_verifier"));
            Assertions.assertEquals("http://localhost/callback",
                    AuthTestSupport.value(handler.body, "redirect_uri"));
            Assertions.assertFalse(response.toString().contains(token));
        } finally {
            server.close();
        }
    }

    @Test
    public void exchangeErrorsDoNotEchoProviderTextOrTokens() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.status = 400;
        handler.responseBody = "{\"error\":\"invalid_grant\","
                + "\"error_description\":\"token=very-secret-value\"}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(server.baseUrl() + "/token");
            try {
                new AuthorizationCodeFlow(config).exchange("code-1", Pkce.createVerifier());
                Assertions.fail("Expected the token request to fail");
            } catch (OAuthException rejected) {
                Assertions.assertEquals("invalid_grant", rejected.getCode());
                Assertions.assertFalse(rejected.getMessage().contains("very-secret-value"));
            }
            handler.status = 401;
            handler.responseBody = "{\"error\":\"unknown-provider-code\","
                    + "\"error_description\":\"another-secret-value\"}";
            try {
                new AuthorizationCodeFlow(config).exchange("code-2", Pkce.createVerifier());
                Assertions.fail("Expected the second token request to fail");
            } catch (IOException rejected) {
                Assertions.assertFalse(rejected.getMessage().contains("another-secret-value"));
                Assertions.assertFalse(rejected.getMessage().contains("unknown-provider-code"));
            }
        } finally {
            server.close();
        }
    }
}
