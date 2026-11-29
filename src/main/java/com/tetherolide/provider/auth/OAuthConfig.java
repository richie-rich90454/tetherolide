package com.tetherolide.provider.auth;

/** Generic OAuth 2.0 settings shared by authorization, device and refresh flows. */
public final class OAuthConfig {

    private String authorizeUrl;
    private String tokenUrl;
    private String deviceAuthorizationUrl;
    private String clientId;
    private String redirectUri;
    private String scopes;
    private boolean usePkce;
    private String protocolName;
    private String protocolVersion;

    public OAuthConfig() {
        this.authorizeUrl = "";
        this.tokenUrl = "";
        this.deviceAuthorizationUrl = "";
        this.clientId = "";
        this.redirectUri = "";
        this.scopes = "";
        this.usePkce = true;
        this.protocolName = "OAuth";
        this.protocolVersion = "2.0";
    }

    public OAuthConfig(String authorizeUrl, String tokenUrl, String clientId,
            String redirectUri, String scopes, boolean usePkce) {
        this();
        this.authorizeUrl = clean(authorizeUrl);
        this.tokenUrl = clean(tokenUrl);
        this.clientId = clean(clientId);
        this.redirectUri = clean(redirectUri);
        this.scopes = clean(scopes);
        this.usePkce = usePkce;
    }

    public String getAuthorizeUrl() {
        return authorizeUrl;
    }

    public void setAuthorizeUrl(String value) {
        this.authorizeUrl = clean(value);
    }

    public String getTokenUrl() {
        return tokenUrl;
    }

    public void setTokenUrl(String value) {
        this.tokenUrl = clean(value);
    }

    public String getDeviceAuthorizationUrl() {
        return deviceAuthorizationUrl;
    }

    public void setDeviceAuthorizationUrl(String value) {
        this.deviceAuthorizationUrl = clean(value);
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String value) {
        this.clientId = clean(value);
    }

    public String getRedirectUri() {
        return redirectUri;
    }

    public void setRedirectUri(String value) {
        this.redirectUri = clean(value);
    }

    public String getScopes() {
        return scopes;
    }

    public void setScopes(String value) {
        this.scopes = clean(value);
    }

    public boolean isUsePkce() {
        return usePkce;
    }

    public void setUsePkce(boolean value) {
        this.usePkce = value;
    }

    public String getProtocolName() {
        return protocolName;
    }

    public void setProtocolName(String value) {
        this.protocolName = clean(value);
    }

    public String getProtocolVersion() {
        return protocolVersion;
    }

    public void setProtocolVersion(String value) {
        this.protocolVersion = clean(value);
    }

    private static String clean(String value) {
        return value == null ? "" : value;
    }
}
