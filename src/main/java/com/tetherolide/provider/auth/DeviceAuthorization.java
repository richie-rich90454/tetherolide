package com.tetherolide.provider.auth;

/** Device authorization response; the device code is kept out of display text. */
public final class DeviceAuthorization {

    private final String deviceCode;
    private final String userCode;
    private final String verificationUri;
    private final long expiresIn;
    private final long interval;

    public DeviceAuthorization(String deviceCode, String userCode, String verificationUri,
            long expiresIn, long interval) {
        this.deviceCode = deviceCode == null ? "" : deviceCode;
        this.userCode = userCode == null ? "" : userCode;
        this.verificationUri = verificationUri == null ? "" : verificationUri;
        this.expiresIn = expiresIn < 0 ? 0 : expiresIn;
        this.interval = interval < 0 ? 0 : interval;
    }

    public String getDeviceCode() {
        return deviceCode;
    }

    public String getUserCode() {
        return userCode;
    }

    public String getVerificationUri() {
        return verificationUri;
    }

    public long getExpiresIn() {
        return expiresIn;
    }

    public long getInterval() {
        return interval;
    }

    public String toString() {
        return "DeviceAuthorization[userCode=" + userCode + ", verificationUri="
                + verificationUri + ", expiresIn=" + expiresIn + "]";
    }
}
