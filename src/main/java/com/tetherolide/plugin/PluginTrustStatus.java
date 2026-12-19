package com.tetherolide.plugin;

/** Outcome of checking a manifest's publisher signature against the trusted keys. */
public enum PluginTrustStatus {
    SIGNED_TRUSTED,
    SIGNED_UNKNOWN_KEY,
    UNSIGNED,
    INVALID_SIGNATURE;

    /** Only a verified signature runs; unsigned plugins need the explicit opt-in. */
    public boolean isRunnable(boolean allowUnsigned) {
        if (this == SIGNED_TRUSTED) {
            return true;
        }
        if (this == UNSIGNED) {
            return allowUnsigned;
        }
        return false;
    }

    public String label() {
        if (this == SIGNED_TRUSTED) {
            return "Signed by a trusted key";
        }
        if (this == SIGNED_UNKNOWN_KEY) {
            return "Signed by an unknown key";
        }
        if (this == INVALID_SIGNATURE) {
            return "Invalid signature";
        }
        return "Unsigned";
    }
}
