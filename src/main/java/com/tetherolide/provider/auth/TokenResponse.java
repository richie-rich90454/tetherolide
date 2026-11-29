package com.tetherolide.provider.auth;

/** Token data held only in memory; callers must never log or serialize it. */
public final class TokenResponse {

    private final String accessToken;
    private final String refreshToken;
    private final String tokenType;
    private final long expiresIn;
    private final long expiresAt;

    public TokenResponse(String accessToken, String refreshToken, String tokenType,
            long expiresIn) {
        this.accessToken = accessToken == null ? "" : accessToken;
        this.refreshToken = refreshToken == null ? "" : refreshToken;
        this.tokenType = tokenType == null ? "" : tokenType;
        this.expiresIn = expiresIn < 0 ? 0 : expiresIn;
        this.expiresAt = computeExpiresAt(this.expiresIn);
    }

    public String getAccessToken() {
        return accessToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public String getTokenType() {
        return tokenType;
    }

    public long getExpiresIn() {
        return expiresIn;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public String toString() {
        return "TokenResponse[tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
    }

    private static long computeExpiresAt(long seconds) {
        long now = System.currentTimeMillis();
        long increment = seconds * 1000L;
        if (seconds > (Long.MAX_VALUE - now) / 1000L) {
            return Long.MAX_VALUE;
        }
        return now + increment;
    }
}
