package com.tetherolide.provider;

import java.io.IOException;

/**
 * A normalized provider failure. The message names the kind and, when known,
 * the HTTP status; it never contains a response body, request text or secret.
 */
public class ProviderFailure extends IOException {

    private static final long serialVersionUID = 1L;

    private final ProviderErrorKind kind;
    private final int status;

    public ProviderFailure(ProviderErrorKind kindValue, int statusValue) {
        super(message(kindValue, statusValue));
        this.kind = kindValue == null ? ProviderErrorKind.UNKNOWN : kindValue;
        this.status = statusValue;
    }

    public ProviderFailure(ProviderErrorKind kindValue) {
        this(kindValue, 0);
    }

    public ProviderErrorKind getKind() {
        return kind;
    }

    public int getStatus() {
        return status;
    }

    private static String message(ProviderErrorKind kindValue, int statusValue) {
        ProviderErrorKind resolved = kindValue == null ? ProviderErrorKind.UNKNOWN : kindValue;
        if (statusValue > 0) {
            return "HTTP " + statusValue + " (" + resolved.label() + ")";
        }
        return "Provider error: " + resolved.label();
    }
}
