package com.tetherolide.plugin;

/** Loaded plugin state that stays visible even when the plugin cannot run. */
public final class PluginDescriptor {

    public enum Status {
        REGISTERED,
        UNTRUSTED,
        INTEGRITY_FAILED
    }

    private final PluginManifest manifest;
    private final Status status;
    private final String reason;

    public PluginDescriptor(PluginManifest manifestValue, Status statusValue, String reasonValue) {
        this.manifest = manifestValue;
        this.status = statusValue;
        this.reason = reasonValue == null ? "" : reasonValue;
    }

    public PluginManifest getManifest() {
        return manifest;
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public boolean isRegistered() {
        return status == Status.REGISTERED;
    }

    public boolean isRunnable() {
        return isRegistered() && manifest.isTrusted();
    }
}
