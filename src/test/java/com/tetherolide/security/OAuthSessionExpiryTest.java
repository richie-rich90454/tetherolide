package com.tetherolide.security;

import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.provider.auth.TokenResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Unknown expiry must not look expired, and a saved expiry must be honored. */
public final class OAuthSessionExpiryTest {

    @Test
    public void freshSessionWithUnknownExpiryIsNotExpired() {
        OAuthSession session = new OAuthSession(new MemoryStore(), "access", "refresh");
        Assertions.assertFalse(session.isExpired());
    }

    @Test
    public void savedExpiryIsUsed() throws IOException {
        OAuthSession session = new OAuthSession(new MemoryStore(), "access", "refresh");
        session.save(new TokenResponse("access", "refresh", "Bearer", 3600L));
        Assertions.assertFalse(session.isExpired());
        Assertions.assertTrue(session.getExpiresAt() > System.currentTimeMillis());
    }

    @Test
    public void missingExpiresInIsTreatedAsUnknown() throws IOException {
        OAuthSession session = new OAuthSession(new MemoryStore(), "access", "refresh");
        session.save(new TokenResponse("access", "refresh", "Bearer", 0L));
        Assertions.assertFalse(session.isExpired());
    }

    @Test
    public void clearedSessionIsExpired() throws IOException {
        OAuthSession session = new OAuthSession(new MemoryStore(), "access", "refresh");
        session.save(new TokenResponse("access", "refresh", "Bearer", 3600L));
        session.clear();
        Assertions.assertTrue(session.isExpired());
    }

    private static final class MemoryStore implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) throws IOException {
            this.secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            String secret = this.secrets.get(reference);
            if (secret == null) {
                throw new IOException("Unknown credential reference");
            }
            return secret;
        }

        public void delete(String reference) throws IOException {
            this.secrets.remove(reference);
        }

        public List<String> list() throws IOException {
            return new ArrayList<String>(this.secrets.keySet());
        }
    }
}
