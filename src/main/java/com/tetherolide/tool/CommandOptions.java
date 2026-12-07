package com.tetherolide.tool;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded options for one command: environment, directory, timeout and live sink. */
public final class CommandOptions {

    public static final int MAX_ENVIRONMENT_ENTRIES = 32;
    public static final int MAX_ENVIRONMENT_NAME = 64;
    public static final int MAX_ENVIRONMENT_VALUE = 4096;
    public static final int MAX_PATH_LENGTH = 1024;

    private long timeoutSeconds;
    private String workingDirectory;
    private final Map<String, String> environment;
    private OutputSink sink;

    public CommandOptions() {
        this.timeoutSeconds = 30L;
        this.workingDirectory = "";
        this.environment = new LinkedHashMap<String, String>();
    }

    public long getTimeoutSeconds() {
        return this.timeoutSeconds;
    }

    public void setTimeoutSeconds(long value) {
        this.timeoutSeconds = value;
    }

    public String getWorkingDirectory() {
        return this.workingDirectory;
    }

    public void setWorkingDirectory(String value) {
        this.workingDirectory = value == null ? "" : value;
    }

    public Map<String, String> getEnvironment() {
        return this.environment;
    }

    public void putEnvironment(String name, String value) {
        if (this.environment.size() >= MAX_ENVIRONMENT_ENTRIES
                && !this.environment.containsKey(name)) {
            throw new IllegalArgumentException("too many environment entries");
        }
        this.environment.put(name, value);
    }

    public OutputSink getSink() {
        return this.sink;
    }

    public void setSink(OutputSink value) {
        this.sink = value;
    }
}
