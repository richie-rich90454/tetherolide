package com.tetherolide.provider.auth;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Browser-based OAuth authorization-code flow with PKCE and a loopback
 * redirect. The user opens the authorization URL, the local listener receives
 * one redirect, the state value is verified, and the code is exchanged. Tokens
 * are only handed to an {@link OAuthSession}, which stores references.
 */
public final class BrowserAuthorizationFlow {

    public static final long DEFAULT_TIMEOUT_MILLIS = 180000L;

    private static final int STATE_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OAuthConfig config;
    private final long timeoutMillis;
    private volatile LoopbackRedirectReceiver activeReceiver;
    private String lastAuthorizationUrl = "";
    private boolean browserOpened;

    public BrowserAuthorizationFlow(OAuthConfig config) {
        this(config, DEFAULT_TIMEOUT_MILLIS);
    }

    public BrowserAuthorizationFlow(OAuthConfig config, long timeoutMillis) {
        if (config == null) {
            throw new IllegalArgumentException("OAuth configuration is required");
        }
        this.config = config;
        this.timeoutMillis = timeoutMillis <= 0L ? DEFAULT_TIMEOUT_MILLIS : timeoutMillis;
    }

    /** Opens the system browser, falling back to a manually opened URL. */
    public TokenResponse authorize() throws IOException {
        return authorize(null, new DesktopBrowserOpener());
    }

    /** Runs the flow and persists the resulting tokens behind session references. */
    public TokenResponse authorize(OAuthSession session) throws IOException {
        return authorize(session, new DesktopBrowserOpener());
    }

    /**
     * Runs the flow with a caller-supplied browser opener. Tests use this to
     * simulate the redirect without a real browser.
     */
    public TokenResponse authorize(OAuthSession session, BrowserOpener opener)
            throws IOException {
        if (config.getAuthorizeUrl().length() == 0 || config.getTokenUrl().length() == 0) {
            throw new IOException("OAuth authorization and token endpoints are required");
        }
        LoopbackRedirectReceiver receiver = new LoopbackRedirectReceiver();
        this.activeReceiver = receiver;
        try {
            String redirectUri = receiver.redirectUri();
            String state = createState();
            String verifier = config.isUsePkce() ? Pkce.createVerifier() : "";
            AuthorizationCodeFlow flow = new AuthorizationCodeFlow(config);
            String url = flow.authorizationUrl(state, verifier, redirectUri);
            this.lastAuthorizationUrl = url;
            this.browserOpened = openBrowser(opener, url);
            LoopbackRedirectReceiver.RedirectResult result = receiver.await(timeoutMillis);
            requireState(state, result.getState());
            if (result.getError().length() > 0) {
                throw new IOException("OAuth authorization was not granted");
            }
            if (result.getCode().length() == 0) {
                throw new IOException("OAuth authorization returned no code");
            }
            TokenResponse response = flow.exchange(result.getCode(), verifier, redirectUri);
            if (session != null) {
                session.save(response);
            }
            return response;
        } finally {
            this.activeReceiver = null;
            receiver.close();
        }
    }

    /** Cancels a running authorization from another thread. */
    public void cancel() {
        LoopbackRedirectReceiver receiver = this.activeReceiver;
        if (receiver != null) {
            receiver.cancel();
        }
    }

    public String getLastAuthorizationUrl() {
        return this.lastAuthorizationUrl;
    }

    public boolean isBrowserOpened() {
        return this.browserOpened;
    }

    /** Constant-time state comparison; a mismatch stops the flow before exchange. */
    static void requireState(String expected, String actual) throws IOException {
        byte[] left = expected == null ? new byte[0]
                : expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] right = actual == null ? new byte[0]
                : actual.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(left, right) || left.length == 0) {
            throw new IOException("OAuth state mismatch; authorization was rejected");
        }
    }

    private static String createState() {
        byte[] bytes = new byte[STATE_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean openBrowser(BrowserOpener opener, String url) {
        if (opener == null) {
            return false;
        }
        try {
            opener.open(url);
            return true;
        } catch (IOException unavailable) {
            // Why: the URL stays available through getLastAuthorizationUrl so
            // the user can open it manually when no browser can be launched.
            return false;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Opens a URL without taking a dependency on a desktop environment. */
    public interface BrowserOpener {

        void open(String url) throws IOException;
    }

    /** Desktop API with an operating-system command fallback. */
    public static final class DesktopBrowserOpener implements BrowserOpener {

        public void open(String url) throws IOException {
            URI target = URI.create(url);
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop desktop = Desktop.getDesktop();
                    if (desktop.isSupported(Desktop.Action.BROWSE)) {
                        desktop.browse(target);
                        return;
                    }
                }
            } catch (IOException unavailable) {
                // Fall through to the operating-system command.
            } catch (RuntimeException unsupported) {
                // Headless runtimes throw instead of reporting no desktop.
            }
            fallThroughToCommand(url);
        }

        private void fallThroughToCommand(String url) throws IOException {
            String os = System.getProperty("os.name", "").toLowerCase();
            ProcessBuilder builder;
            if (os.contains("win")) {
                builder = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
            } else if (os.contains("mac")) {
                builder = new ProcessBuilder("open", url);
            } else {
                builder = new ProcessBuilder("xdg-open", url);
            }
            builder.start();
        }
    }
}
