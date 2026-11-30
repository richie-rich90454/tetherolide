package com.tetherolide.provider.auth;

import java.io.IOException;

/** OAuth failure with a normalized error code and no provider-supplied message text. */
public class OAuthException extends IOException {

    private static final long serialVersionUID = 1L;

    private final String code;

    public OAuthException(String code, String message) {
        super(message);
        this.code = code == null ? "" : code;
    }

    public String getCode() {
        return code;
    }
}
