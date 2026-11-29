package com.tetherolide.provider.auth;

import java.io.IOException;
import java.lang.reflect.Field;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Sessions keep token material in the credential store, never in session fields. */
public final class OAuthSessionTest {

    @Test
    public void saveStoresTokensOnlyBehindReferences() throws IOException, IllegalAccessException {
        AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
        OAuthSession session = new OAuthSession(store, "access-ref", "refresh-ref");
        TokenResponse response =
                new TokenResponse("access-secret", "refresh-secret", "Bearer", 3600L);
        session.save(response);
        Assertions.assertEquals("access-secret", store.read("access-ref"));
        Assertions.assertEquals("refresh-secret", store.read("refresh-ref"));
        Assertions.assertFalse(session.toString().contains("access-secret"));
        Assertions.assertFalse(session.toString().contains("refresh-secret"));
        Field[] fields = OAuthSession.class.getDeclaredFields();
        for (int index = 0; index < fields.length; index++) {
            fields[index].setAccessible(true);
            Object fieldValue = fields[index].get(session);
            Assertions.assertFalse("access-secret".equals(fieldValue));
            Assertions.assertFalse("refresh-secret".equals(fieldValue));
        }
        Assertions.assertFalse(session.isExpired());
    }

    @Test
    public void refreshRotatesStoredCredentials() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.responseBody = "{\"access_token\":\"rotated-access-secret\","
                + "\"refresh_token\":\"rotated-refresh-secret\",\"token_type\":\"Bearer\","
                + "\"expires_in\":900}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
            OAuthSession session = new OAuthSession(store, "access-ref", "refresh-ref");
            session.save(new TokenResponse("old-access-secret", "old-refresh-secret",
                    "Bearer", 60L));
            OAuthConfig config = new OAuthConfig();
            config.setTokenUrl(server.baseUrl() + "/token");
            TokenResponse rotated = session.refresh(config);
            Assertions.assertEquals("rotated-access-secret", rotated.getAccessToken());
            Assertions.assertEquals("rotated-access-secret", store.read("access-ref"));
            Assertions.assertEquals("rotated-refresh-secret", store.read("refresh-ref"));
            Assertions.assertEquals("old-refresh-secret",
                    AuthTestSupport.value(handler.body, "refresh_token"));
            Assertions.assertEquals(rotated.getExpiresAt(), session.getExpiresAt());
        } finally {
            server.close();
        }
    }

    @Test
    public void clearDeletesStoredCredentials() throws IOException {
        AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
        OAuthSession session = new OAuthSession(store, "access-ref", "refresh-ref");
        session.save(new TokenResponse("access-secret", "refresh-secret", "Bearer", 60L));
        session.clear();
        Assertions.assertTrue(store.list().isEmpty());
        Assertions.assertTrue(session.isExpired());
    }
}
