package com.tetherolide.provider;

/**
 * Small normalized error taxonomy shared by every protocol adapter.
 *
 * HTTP status codes and provider error codes map into one of these values so
 * callers can react (retry, re-authenticate, surface to the user) without
 * parsing provider-specific text. Provider messages are never copied into an
 * error because they can echo request content or credentials.
 */
public enum ProviderErrorKind {

    AUTH("authentication"),
    RATE_LIMIT("rate limit"),
    UNAVAILABLE("unavailable"),
    INVALID_REQUEST("invalid request"),
    CONTENT_FILTER("content filter"),
    UNKNOWN("unknown");

    private final String label;

    ProviderErrorKind(String labelValue) {
        this.label = labelValue;
    }

    public String label() {
        return label;
    }

    /** Maps an HTTP status code to the normalized kind. */
    public static ProviderErrorKind fromStatus(int status) {
        if (status == 401 || status == 403) {
            return AUTH;
        }
        if (status == 429) {
            return RATE_LIMIT;
        }
        if (status == 408 || status == 425 || status >= 500) {
            return UNAVAILABLE;
        }
        if (status == 400 || status == 404 || status == 405 || status == 409
                || status == 413 || status == 415 || status == 422) {
            return INVALID_REQUEST;
        }
        if (status == 451) {
            return CONTENT_FILTER;
        }
        return UNKNOWN;
    }

    /** Maps a provider error code string to the normalized kind. */
    public static ProviderErrorKind fromCode(String code) {
        if (code == null) {
            return UNKNOWN;
        }
        String value = code.trim().toLowerCase();
        if (value.length() == 0) {
            return UNKNOWN;
        }
        ProviderErrorKind numeric = numericKind(value);
        if (numeric != null) {
            return numeric;
        }
        if (matchesAuth(value)) {
            return AUTH;
        }
        if (matchesRate(value)) {
            return RATE_LIMIT;
        }
        if (matchesUnavailable(value)) {
            return UNAVAILABLE;
        }
        if (matchesContent(value)) {
            return CONTENT_FILTER;
        }
        if (matchesInvalid(value)) {
            return INVALID_REQUEST;
        }
        return UNKNOWN;
    }

    private static ProviderErrorKind numericKind(String value) {
        try {
            return fromStatus(Integer.parseInt(value));
        } catch (NumberFormatException notNumeric) {
            // why: provider codes are usually names, not status numbers
            return null;
        }
    }

    private static boolean matchesAuth(String value) {
        return value.contains("auth") || value.contains("api_key") || value.contains("api-key")
                || value.contains("permission") || value.contains("unauthorized")
                || value.contains("forbidden") || value.contains("credential");
    }

    private static boolean matchesRate(String value) {
        return value.contains("rate") || value.contains("quota") || value.contains("exhausted")
                || value.contains("429");
    }

    private static boolean matchesUnavailable(String value) {
        return value.contains("overload") || value.contains("unavailable")
                || value.contains("server_error") || value.contains("timeout");
    }

    private static boolean matchesContent(String value) {
        return value.contains("content_filter") || value.contains("content_policy")
                || value.contains("safety") || value.contains("blocked");
    }

    private static boolean matchesInvalid(String value) {
        return value.contains("invalid") || value.contains("bad_request")
                || value.contains("not_found") || value.contains("unsupported");
    }
}
