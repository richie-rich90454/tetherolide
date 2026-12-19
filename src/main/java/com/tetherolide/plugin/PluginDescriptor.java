package com.tetherolide.plugin;

import java.util.ArrayList;
import java.util.List;

/** Loaded plugin state that stays visible even when the plugin cannot run. */
public final class PluginDescriptor {

    public enum Status {
        REGISTERED,
        UNTRUSTED,
        INTEGRITY_FAILED,
        DEPENDENCY_FAILED,
        START_FAILED
    }

    private static final int MAX_TOOL_NAMES = 64;
    private static final int MAX_TOOL_NAME_CHARS = 128;

    private final PluginManifest manifest;
    private final Object lock = new Object();
    private final ArrayList<String> toolNames = new ArrayList<String>();
    private final PluginTrustStatus trustStatus;
    private final boolean runnable;
    private final String trustWarning;
    private Status status;
    private String reason;

    public PluginDescriptor(PluginManifest manifestValue, Status statusValue, String reasonValue) {
        this(manifestValue, statusValue, reasonValue,
            manifestValue.isSigned() ? PluginTrustStatus.SIGNED_UNKNOWN_KEY
                : PluginTrustStatus.UNSIGNED,
            manifestValue.isTrusted(), "");
    }

    public PluginDescriptor(PluginManifest manifestValue, Status statusValue, String reasonValue,
            PluginTrustStatus trustStatusValue, boolean runnableValue,
            String trustWarningValue) {
        this.manifest = manifestValue;
        this.status = statusValue;
        this.reason = reasonValue == null ? "" : reasonValue;
        this.trustStatus = trustStatusValue == null
            ? PluginTrustStatus.UNSIGNED : trustStatusValue;
        this.runnable = runnableValue;
        this.trustWarning = trustWarningValue == null ? "" : trustWarningValue;
    }

    public PluginTrustStatus getTrustStatus() {
        return trustStatus;
    }

    /** Visible warning for a plugin that runs without a verified publisher. */
    public String getTrustWarning() {
        return trustWarning;
    }

    public PluginManifest getManifest() {
        return manifest;
    }

    public Status getStatus() {
        synchronized (lock) {
            return status;
        }
    }

    public String getReason() {
        synchronized (lock) {
            return reason;
        }
    }

    public boolean isRegistered() {
        return getStatus() == Status.REGISTERED;
    }

    public boolean isRunnable() {
        return isRegistered() && runnable;
    }

    /** Records a start failure so the page can show why no tools were exposed. */
    public void markStartFailed(String message) {
        synchronized (lock) {
            status = Status.START_FAILED;
            reason = message == null ? "Plugin failed to start" : message;
        }
    }

    /** Records an unresolved dependency so the plugin is never started silently. */
    public void markDependencyFailed(String message) {
        synchronized (lock) {
            status = Status.DEPENDENCY_FAILED;
            reason = message == null ? "Plugin dependencies could not be resolved" : message;
        }
    }

    public void markStarted() {
        synchronized (lock) {
            status = Status.REGISTERED;
            reason = "";
        }
    }

    public void setMessage(String message) {
        synchronized (lock) {
            reason = message == null ? "" : message;
        }
    }

    public void setToolNames(List<String> names) {
        synchronized (lock) {
            toolNames.clear();
            for (int index = 0; index < names.size() && toolNames.size() < MAX_TOOL_NAMES;
                    index++) {
                String name = names.get(index);
                if (name != null && name.length() > 0 && name.length() <= MAX_TOOL_NAME_CHARS
                        && !toolNames.contains(name)) {
                    toolNames.add(name);
                }
            }
        }
    }

    public List<String> getToolNames() {
        synchronized (lock) {
            return new ArrayList<String>(toolNames);
        }
    }
}
