package com.tetherolide.provider.auth;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.util.Map;

/** Device Authorization Grant from RFC 8628 with bounded polling and cancellation. */
public final class DeviceAuthorizationFlow {

    private static final long DEFAULT_INTERVAL_SECONDS = 5L;
    private static final long MAX_INTERVAL_MILLIS = 60000L;
    private static final long SLEEP_SLICE_MILLIS = 200L;

    private final OAuthConfig config;
    private volatile boolean canceled;

    public DeviceAuthorizationFlow(OAuthConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("OAuth configuration is required");
        }
        this.config = config;
    }

    public DeviceAuthorization request() throws IOException {
        String endpoint = config.getDeviceAuthorizationUrl();
        if (endpoint.length() == 0) {
            throw new IOException("OAuth device authorization endpoint is not configured");
        }
        OAuthForms form = new OAuthForms();
        if (config.getClientId().length() > 0) {
            form.add("client_id", config.getClientId());
        }
        if (config.getScopes().length() > 0) {
            form.add("scope", config.getScopes());
        }
        String body = TokenEndpoint.postForm(endpoint, form.body());
        Map<String, String> fields = Json.object(body);
        String deviceCode = value(fields.get("device_code"));
        if (deviceCode.length() == 0) {
            throw new IOException("OAuth device response has no device code");
        }
        long expiresIn = Json.number(value(fields.get("expires_in")), 0L);
        if (expiresIn <= 0) {
            throw new IOException("OAuth device response has no expiry");
        }
        long interval = Json.number(value(fields.get("interval")), DEFAULT_INTERVAL_SECONDS);
        if (interval <= 0) {
            interval = DEFAULT_INTERVAL_SECONDS;
        }
        return new DeviceAuthorization(deviceCode, value(fields.get("user_code")),
                value(fields.get("verification_uri")), expiresIn, interval);
    }

    public TokenResponse poll(DeviceAuthorization authorization) throws IOException {
        if (authorization == null || authorization.getDeviceCode().length() == 0) {
            throw new IOException("Device authorization is missing");
        }
        long deadline = deadline(authorization.getExpiresIn());
        long intervalMillis = Math.min(authorization.getInterval(), MAX_INTERVAL_MILLIS / 1000L)
                * 1000L;
        while (true) {
            ensureActive(deadline);
            try {
                return TokenEndpoint.post(config.getTokenUrl(), deviceForm(authorization));
            } catch (OAuthException rejected) {
                String code = rejected.getCode();
                if ("authorization_pending".equals(code)) {
                    waitForNextPoll(intervalMillis, deadline);
                    continue;
                }
                // RFC 8628 requires a five-second increase after slow_down.
                if ("slow_down".equals(code)) {
                    intervalMillis = Math.min(intervalMillis + 5000L, MAX_INTERVAL_MILLIS);
                    waitForNextPoll(intervalMillis, deadline);
                    continue;
                }
                throw rejected;
            }
        }
    }

    public void cancel() {
        this.canceled = true;
    }

    public boolean isCanceled() {
        return canceled;
    }

    private String deviceForm(DeviceAuthorization authorization) {
        OAuthForms form = new OAuthForms();
        form.add("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
        form.add("device_code", authorization.getDeviceCode());
        if (config.getClientId().length() > 0) {
            form.add("client_id", config.getClientId());
        }
        return form.body();
    }

    private long deadline(long seconds) {
        long now = System.nanoTime();
        long available = Long.MAX_VALUE - now;
        if (seconds > available / 1000000000L) {
            return Long.MAX_VALUE;
        }
        return now + seconds * 1000000000L;
    }

    private void ensureActive(long deadline) throws IOException {
        if (canceled) {
            throw new IOException("OAuth device authorization was canceled");
        }
        if (System.nanoTime() >= deadline) {
            throw new IOException("OAuth device authorization expired");
        }
    }

    private void waitForNextPoll(long millis, long deadline) throws IOException {
        long remaining = millis;
        while (remaining > 0) {
            ensureActive(deadline);
            long slice = Math.min(remaining, SLEEP_SLICE_MILLIS);
            try {
                Thread.sleep(slice);
            } catch (InterruptedException interrupted) {
                // Restoring the flag lets callers observe cancellation of the worker thread.
                Thread.currentThread().interrupt();
                throw new IOException("OAuth device polling interrupted", interrupted);
            }
            remaining -= slice;
        }
        ensureActive(deadline);
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }
}
