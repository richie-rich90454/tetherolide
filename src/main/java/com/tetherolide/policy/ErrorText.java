package com.tetherolide.policy;

import java.util.Locale;

/** Filters untrusted error text before it is reported or stored. */
public final class ErrorText {

    // Why: any of these markers means the text may carry a credential, so it is dropped.
    private static final String[] KEY_MARKERS = {
        "api_key", "apikey", "api-key", "secret", "token", "password", "passwd",
        "authorization", "bearer ", "credential", "private_key", "private-key",
        "access_key", "access-key", "client_secret", "client-secret", "client_id", "sk-"
    };

    private ErrorText() {
    }

    public static String safe(String text, String fallback) {
        if (text == null || text.length() == 0) {
            return fallback;
        }
        String lowered = text.toLowerCase(Locale.ROOT);
        for (int index = 0; index < KEY_MARKERS.length; index++) {
            if (lowered.indexOf(KEY_MARKERS[index]) >= 0) {
                return fallback;
            }
        }
        return text;
    }
}
