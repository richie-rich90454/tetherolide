package com.tetherolide.provider.auth;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Loopback redirect, state validation, PKCE exchange, timeout and persistence. */
public final class BrowserAuthorizationFlowTest {

    @Test
    public void loopbackRedirectExchangesCodeAndPersistsOnlyReferences() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.responseBody = "{\"access_token\":\"browser-access-secret\","
                + "\"refresh_token\":\"browser-refresh-secret\",\"token_type\":\"Bearer\","
                + "\"expires_in\":600}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setAuthorizeUrl("https://example.test/authorize");
            config.setTokenUrl(server.baseUrl() + "/token");
            config.setClientId("client-1");
            config.setScopes("openid");
            AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
            OAuthSession session = new OAuthSession(store, "access-ref", "refresh-ref");
            RedirectingBrowser browser = new RedirectingBrowser(null);

            TokenResponse response = new BrowserAuthorizationFlow(config)
                    .authorize(session, browser);

            Assertions.assertEquals("browser-access-secret", response.getAccessToken());
            Assertions.assertEquals("browser-access-secret", store.read("access-ref"));
            Assertions.assertEquals("browser-refresh-secret", store.read("refresh-ref"));
            String authorizeQuery = browser.authorizationUrl
                    .substring(browser.authorizationUrl.indexOf('?') + 1);
            String expectedChallenge =
                    AuthTestSupport.value(authorizeQuery, "code_challenge");
            Assertions.assertEquals(expectedChallenge,
                    Pkce.challenge(AuthTestSupport.value(handler.body, "code_verifier")));
            Assertions.assertEquals("authorization_code",
                    AuthTestSupport.value(handler.body, "grant_type"));
            Assertions.assertEquals("test-code", AuthTestSupport.value(handler.body, "code"));
            Assertions.assertEquals(AuthTestSupport.value(authorizeQuery, "redirect_uri"),
                    AuthTestSupport.value(handler.body, "redirect_uri"));
            Assertions.assertFalse(handler.body.contains("browser-access-secret"));
        } finally {
            server.close();
        }
    }

    @Test
    public void stateMismatchIsRejectedBeforeTokenExchange() throws IOException {
        OAuthFixtureHandler handler = new OAuthFixtureHandler();
        handler.responseBody = "{\"access_token\":\"must-not-be-requested\"}";
        AuthFixtureServer server = new AuthFixtureServer(handler);
        try {
            OAuthConfig config = new OAuthConfig();
            config.setAuthorizeUrl("https://example.test/authorize");
            config.setTokenUrl(server.baseUrl() + "/token");
            config.setClientId("client-1");
            AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
            OAuthSession session = new OAuthSession(store, "access-ref", "refresh-ref");

            try {
                new BrowserAuthorizationFlow(config)
                        .authorize(session, new RedirectingBrowser("attacker-state"));
                Assertions.fail("Expected the state mismatch to stop the flow");
            } catch (IOException rejected) {
                Assertions.assertTrue(rejected.getMessage().contains("state"));
                Assertions.assertFalse(rejected.getMessage().contains("test-code"));
            }
            Assertions.assertEquals(0, handler.calls);
            Assertions.assertTrue(store.list().isEmpty());
        } finally {
            server.close();
        }
    }

    @Test
    public void timeoutClosesTheListenerAndStopsCleanly() throws IOException {
        OAuthConfig config = new OAuthConfig();
        config.setAuthorizeUrl("https://example.test/authorize");
        config.setTokenUrl("https://example.test/token");
        config.setClientId("client-1");
        long started = System.nanoTime();
        try {
            new BrowserAuthorizationFlow(config, 250L)
                    .authorize(null, new SilentBrowser());
            Assertions.fail("Expected the bounded wait to time out");
        } catch (IOException timedOut) {
            Assertions.assertTrue(timedOut.getMessage().contains("timed out"));
        }
        long elapsedMillis = (System.nanoTime() - started) / 1000000L;
        Assertions.assertTrue(elapsedMillis < 5000L);
    }

    @Test
    public void cancelStopsARunningFlow() throws IOException {
        OAuthConfig config = new OAuthConfig();
        config.setAuthorizeUrl("https://example.test/authorize");
        config.setTokenUrl("https://example.test/token");
        config.setClientId("client-1");
        final BrowserAuthorizationFlow flow =
                new BrowserAuthorizationFlow(config, 10000L);
        Thread canceller = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                flow.cancel();
            }
        });
        canceller.start();
        long started = System.nanoTime();
        try {
            flow.authorize(null, new SilentBrowser());
            Assertions.fail("Expected cancellation to stop the flow");
        } catch (IOException canceled) {
            Assertions.assertTrue(canceled.getMessage().contains("canceled"));
        }
        long elapsedMillis = (System.nanoTime() - started) / 1000000L;
        Assertions.assertTrue(elapsedMillis < 5000L);
    }

    /** Simulates the browser by calling the loopback redirect URI. */
    private static final class RedirectingBrowser
            implements BrowserAuthorizationFlow.BrowserOpener {

        private final String stateOverride;
        private String authorizationUrl = "";

        RedirectingBrowser(String stateOverride) {
            this.stateOverride = stateOverride;
        }

        public void open(String url) throws IOException {
            this.authorizationUrl = url;
            String query = url.substring(url.indexOf('?') + 1);
            String redirect = AuthTestSupport.value(query, "redirect_uri");
            String state = this.stateOverride == null
                    ? AuthTestSupport.value(query, "state") : this.stateOverride;
            String target = redirect + "?code=test-code&state="
                    + URLEncoder.encode(state, StandardCharsets.UTF_8);
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder(URI.create(target)).GET().build();
            try {
                client.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Redirect was interrupted", interrupted);
            }
        }
    }

    private static final class SilentBrowser
            implements BrowserAuthorizationFlow.BrowserOpener {

        public void open(String url) {
            // No browser action; the flow must bound the wait itself.
        }
    }
}
