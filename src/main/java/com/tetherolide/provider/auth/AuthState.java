package com.tetherolide.provider.auth;

/**
 * Refresh lifecycle for one provider account. It records only timestamps and
 * a normalized error kind; tokens stay in the credential store.
 */
public final class AuthState {

    public static final String ERROR_NONE = "";
    public static final String ERROR_NETWORK = "network";
    public static final String ERROR_REJECTED = "rejected";
    public static final String ERROR_MISSING_CREDENTIALS = "missing-credentials";
    public static final String ERROR_UNKNOWN = "unknown";

    private long expiresAt;
    private long lastRefreshAt;
    private long lastErrorAt;
    private String lastErrorKind = ERROR_NONE;

    public synchronized void markRefreshed(long expiresAtValue, long now) {
        this.expiresAt = expiresAtValue;
        this.lastRefreshAt = now;
        this.lastErrorKind = ERROR_NONE;
        this.lastErrorAt = 0L;
    }

    public synchronized void markFailed(String errorKind, long now) {
        this.lastErrorKind = errorKind == null || errorKind.length() == 0
                ? ERROR_UNKNOWN : errorKind;
        this.lastErrorAt = now;
    }

    /** Updates the expiry observed from a session without claiming a refresh. */
    public synchronized void observeExpiry(long expiresAtValue) {
        if (expiresAtValue > 0L) {
            this.expiresAt = expiresAtValue;
        }
    }

    public synchronized boolean isExpired(long now) {
        return this.expiresAt > 0L && now >= this.expiresAt;
    }

    public synchronized long getExpiresAt() {
        return this.expiresAt;
    }

    public synchronized long getLastRefreshAt() {
        return this.lastRefreshAt;
    }

    public synchronized long getLastErrorAt() {
        return this.lastErrorAt;
    }

    public synchronized String getLastErrorKind() {
        return this.lastErrorKind;
    }

    public synchronized String toString() {
        return "AuthState[expiresAt=" + this.expiresAt + ", lastRefreshAt="
                + this.lastRefreshAt + ", lastErrorKind=" + this.lastErrorKind + "]";
    }
}
